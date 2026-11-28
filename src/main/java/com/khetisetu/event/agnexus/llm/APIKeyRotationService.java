package com.khetisetu.event.agnexus.llm;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Manages rotation of multiple API keys per LLM provider.
 * Tracks usage using in-memory counters (with Redis fallback for distributed environments).
 * When a key hits a rate limit, it is marked as exhausted and the next key is used.
 *
 * <p>Keys come from two sources, merged on every read: the env-configured
 * {@code llm.<provider>.api.keys} list (static, set at deploy time) and admin-added keys in
 * the {@code llm_api_keys} Mongo collection (dynamic — add/remove at runtime, no redeploy).
 * Env keys always come first in the merged list so existing exhaustion-index behavior for
 * them is unaffected by DB keys being added or removed later.</p>
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class APIKeyRotationService {

    @Value("${llm.gemini.api.keys:}")
    private String geminiKeysConfig;

    @Value("${llm.groq.api.keys:}")
    private String groqKeysConfig;

    @Value("${llm.key.rate-limit-per-minute:15}")
    private int rateLimitPerMinute;

    private final RedisTemplate<String, String> redisTemplate;
    private final ApiKeyEntryRepository apiKeyEntryRepository;

    /** Provider → env-configured keys (static, parsed once). */
    private volatile Map<String, List<String>> envKeys;

    /** Provider → current key index into the merged (env + DB) list. */
    private final Map<String, AtomicInteger> currentKeyIndex = new ConcurrentHashMap<>();

    /** Provider:KeyIndex → exhausted until timestamp */
    private final Map<String, Long> exhaustedKeys = new ConcurrentHashMap<>();

    private void initEnvKeysIfNeeded() {
        if (envKeys != null) return;
        Map<String, List<String>> parsed = new ConcurrentHashMap<>();
        List<String> gemini = parseKeys(geminiKeysConfig);
        if (!gemini.isEmpty()) {
            parsed.put("gemini", gemini);
            log.info("Loaded {} env-configured Gemini API keys", gemini.size());
        }
        List<String> groq = parseKeys(groqKeysConfig);
        if (!groq.isEmpty()) {
            parsed.put("groq", groq);
            log.info("Loaded {} env-configured Groq API keys", groq.size());
        }
        envKeys = parsed;
    }

    /** Env keys first, then enabled admin-added DB keys — fresh DB read every call. */
    private List<String> allKeys(String providerName) {
        initEnvKeysIfNeeded();
        List<String> merged = new ArrayList<>(envKeys.getOrDefault(providerName, List.of()));
        try {
            apiKeyEntryRepository.findByProviderAndEnabledTrue(providerName)
                    .forEach(e -> merged.add(e.getKeyValue()));
        } catch (Exception e) {
            log.warn("Could not load admin-added API keys for {}: {}", providerName, e.getMessage());
        }
        return merged;
    }

    /**
     * Get the current API key for a provider. Returns null if none available.
     *
     * @param providerName provider identifier (e.g., "gemini", "grok")
     * @return current API key, or null if no keys configured / all exhausted
     */
    public String getCurrentKey(String providerName) {
        List<String> keys = allKeys(providerName);
        if (keys.isEmpty()) return null;

        AtomicInteger indexHolder = currentKeyIndex.computeIfAbsent(providerName, k -> new AtomicInteger(0));
        int totalKeys = keys.size();

        // Try to find a non-exhausted key starting from current index
        for (int attempt = 0; attempt < totalKeys; attempt++) {
            int idx = indexHolder.get() % totalKeys;
            String exhaustionKey = providerName + ":" + idx;

            Long exhaustedUntil = exhaustedKeys.get(exhaustionKey);
            if (exhaustedUntil != null && System.currentTimeMillis() < exhaustedUntil) {
                // This key is still exhausted, try next
                indexHolder.compareAndSet(idx, (idx + 1) % totalKeys);
                continue;
            }

            // Key is available, remove exhaustion if expired
            if (exhaustedUntil != null) {
                exhaustedKeys.remove(exhaustionKey);
            }

            return keys.get(idx);
        }

        log.error("All {} API keys for provider '{}' are exhausted", totalKeys, providerName);
        return null;
    }

    /**
     * Mark the current key as rate-limited and rotate to the next one.
     *
     * @param providerName provider identifier
     */
    public void markCurrentKeyExhausted(String providerName) {
        List<String> keys = allKeys(providerName);
        if (keys.isEmpty()) return;

        AtomicInteger indexHolder = currentKeyIndex.computeIfAbsent(providerName, k -> new AtomicInteger(0));
        int currentIdx = indexHolder.get() % keys.size();
        String exhaustionKey = providerName + ":" + currentIdx;

        // Exhaust this key for 60 seconds
        exhaustedKeys.put(exhaustionKey, System.currentTimeMillis() + 60_000);
        log.warn("API key {} for '{}' marked as exhausted for 60s. Rotating to next key.", currentIdx, providerName);

        // Move to next key
        indexHolder.set((currentIdx + 1) % keys.size());

        // Track in Redis for distributed environments
        try {
            String redisKey = "llm:key:exhausted:" + exhaustionKey;
            redisTemplate.opsForValue().set(redisKey, "1", 60, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.debug("Redis unavailable for key rotation tracking, using in-memory only");
        }
    }

    /** Admin control: force-rotate a provider's key right now, without needing a 429 first. */
    public void forceRotate(String providerName) {
        markCurrentKeyExhausted(providerName);
    }

    /**
     * Check if the provider has any available keys.
     *
     * @param providerName provider identifier
     * @return true if at least one key is available
     */
    public boolean hasAvailableKeys(String providerName) {
        return getCurrentKey(providerName) != null;
    }

    /**
     * Get the total number of configured keys for a provider (env + admin-added).
     */
    public int getKeyCount(String providerName) {
        return allKeys(providerName).size();
    }

    /** How many of this provider's keys are currently sitting out a 60s exhaustion cooldown. */
    public int getExhaustedKeyCount(String providerName) {
        int total = getKeyCount(providerName);
        long now = System.currentTimeMillis();
        int exhausted = 0;
        for (int i = 0; i < total; i++) {
            Long until = exhaustedKeys.get(providerName + ":" + i);
            if (until != null && now < until) exhausted++;
        }
        return exhausted;
    }

    // ---------- Admin: add/remove DB-backed keys ----------

    public ApiKeyEntry addKey(String provider, String keyValue, String label) {
        if (keyValue == null || keyValue.isBlank()) {
            throw new IllegalArgumentException("Key value cannot be blank");
        }
        ApiKeyEntry entry = ApiKeyEntry.builder()
                .id(UUID.randomUUID().toString())
                .provider(provider)
                .keyValue(keyValue.trim())
                .label(label)
                .enabled(true)
                .addedAt(Instant.now())
                .build();
        return apiKeyEntryRepository.save(entry);
    }

    public void removeKey(String id) {
        apiKeyEntryRepository.deleteById(id);
    }

    public void setKeyEnabled(String id, boolean enabled) {
        apiKeyEntryRepository.findById(id).ifPresent(e -> {
            e.setEnabled(enabled);
            apiKeyEntryRepository.save(e);
        });
    }

    /** Admin-added keys only (env keys aren't individually manageable — they're config). */
    public List<ApiKeyEntry> listManagedKeys() {
        return apiKeyEntryRepository.findAllByOrderByProviderAscAddedAtAsc();
    }

    public int getEnvKeyCount(String providerName) {
        initEnvKeysIfNeeded();
        return envKeys.getOrDefault(providerName, List.of()).size();
    }

    private List<String> parseKeys(String keysString) {
        if (keysString == null || keysString.isBlank()) {
            return List.of();
        }
        return Arrays.stream(keysString.split(","))
                .map(String::trim)
                .filter(k -> !k.isEmpty())
                .collect(Collectors.toList());
    }
}
