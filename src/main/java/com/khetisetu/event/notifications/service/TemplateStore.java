package com.khetisetu.event.notifications.service;

import com.khetisetu.event.notifications.model.NotificationTemplateDoc;
import com.khetisetu.event.notifications.repository.NotificationTemplateRepository;
import com.khetisetu.event.notifications.util.LanguageCodes;
import com.khetisetu.event.notifications.util.LayoutSelector;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Finds admin-edited templates in Mongo ({@code notification_templates}).
 *
 * <ul>
 *   <li>Content: the user's language first, then English. Empty when neither exists,
 *       so the caller falls back to the template files in the jar.</li>
 *   <li>Layout: see {@link LayoutSelector}.</li>
 * </ul>
 *
 * <p>Results, including "not found", are cached for 60 seconds: admin edits show
 * up within a minute and Mongo isn't queried on every notification. If Mongo is
 * unreachable we keep the last known result (or nothing), so sending carries on
 * with the file templates instead of failing.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TemplateStore {

    private static final Duration CACHE_TTL = Duration.ofSeconds(60);

    private final NotificationTemplateRepository repository;
    private final TenantService tenantService;

    private final Map<String, CachedValue<Optional<NotificationTemplateDoc>>> contentCache = new ConcurrentHashMap<>();
    private final Map<String, CachedValue<List<NotificationTemplateDoc>>> layoutCache = new ConcurrentHashMap<>();

    private record CachedValue<T>(T value, Instant loadedAt) {
        boolean isFresh() {
            return Instant.now().isBefore(loadedAt.plus(CACHE_TTL));
        }
    }

    /** Content template in the user's language, else English, else empty. */
    public Optional<NotificationTemplateDoc> findContent(String tenantId, String name, String channel, String language) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        String tenant = resolveTenantId(tenantId);
        String userLanguage = LanguageCodes.normalize(language);

        Optional<NotificationTemplateDoc> inUserLanguage = findContentInLanguage(tenant, name, channel, userLanguage);
        if (inUserLanguage.isPresent() || LanguageCodes.DEFAULT.equals(userLanguage)) {
            return inUserLanguage;
        }
        return findContentInLanguage(tenant, name, channel, LanguageCodes.DEFAULT);
    }

    /** The layout to wrap emails in right now, in the user's language (else English). Empty = no layouts in the DB. */
    public Optional<NotificationTemplateDoc> findActiveLayout(String tenantId, String language) {
        String tenant = resolveTenantId(tenantId);
        List<NotificationTemplateDoc> layouts = cached(layoutCache, tenant,
                () -> repository.findEnabledLayouts(tenant), List.of());
        return LayoutSelector.pick(layouts, LanguageCodes.normalize(language), Instant.now());
    }

    /** Direct lookup for the admin preview. Not cached, so the admin always sees what is saved. */
    public Optional<NotificationTemplateDoc> findById(String id) {
        return repository.findById(id);
    }

    public void clearCache() {
        contentCache.clear();
        layoutCache.clear();
    }

    private Optional<NotificationTemplateDoc> findContentInLanguage(String tenant, String name, String channel, String language) {
        String cacheKey = String.join("|", tenant, name, String.valueOf(channel), language);
        return cached(contentCache, cacheKey,
                () -> repository.findEnabledContent(tenant, name, channel, language).stream().findFirst(),
                Optional.empty());
    }

    private String resolveTenantId(String tenantId) {
        return (tenantId == null || tenantId.isBlank()) ? tenantService.defaultTenantId() : tenantId;
    }

    /**
     * Returns the cached value while fresh, otherwise loads it again.
     * If loading fails: the stale value if we have one, else {@code whenUnavailable}.
     */
    private <T> T cached(Map<String, CachedValue<T>> cache, String key, Supplier<T> loader, T whenUnavailable) {
        CachedValue<T> entry = cache.get(key);
        if (entry != null && entry.isFresh()) {
            return entry.value();
        }
        try {
            T value = loader.get();
            cache.put(key, new CachedValue<>(value, Instant.now()));
            return value;
        } catch (Exception e) {
            log.warn("Could not read notification templates from Mongo ({}): {}", key, e.getMessage());
            return entry != null ? entry.value() : whenUnavailable;
        }
    }
}
