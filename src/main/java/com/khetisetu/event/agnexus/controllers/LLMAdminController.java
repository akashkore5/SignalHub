package com.khetisetu.event.agnexus.controllers;

import com.khetisetu.event.agnexus.llm.APIKeyRotationService;
import com.khetisetu.event.agnexus.llm.ApiKeyEntry;
import com.khetisetu.event.agnexus.llm.LLMProviderRouter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Admin management of LLM providers and API keys. Protected by ApiKeyAuthFilter the same way
 * as /api/agent/admin/**.
 */
@RestController
@RequestMapping("/api/agent/admin/llm")
@RequiredArgsConstructor
public class LLMAdminController {

    private final LLMProviderRouter llmRouter;
    private final APIKeyRotationService keyRotation;

    public record ProviderDetail(String name, boolean available, int envKeyCount, int managedKeyCount,
            int exhaustedKeyCount, int totalKeyCount) {}

    /** Per-provider status: availability, how many keys (env vs admin-added), how many are
     *  currently sitting out a rate-limit cooldown. */
    @GetMapping("/providers")
    public ResponseEntity<List<ProviderDetail>> providers() {
        var statuses = llmRouter.getProviderStatuses();
        List<ProviderDetail> details = statuses.values().stream()
                .map(s -> new ProviderDetail(
                        s.name(),
                        s.available(),
                        keyRotation.getEnvKeyCount(s.name()),
                        (int) keyRotation.listManagedKeys().stream().filter(k -> k.getProvider().equals(s.name())).count(),
                        keyRotation.getExhaustedKeyCount(s.name()),
                        s.totalKeys()))
                .collect(Collectors.toList());
        return ResponseEntity.ok(details);
    }

    /** Admin-added keys only — env-configured keys aren't individually listed (no admin handle
     *  on them, they're just config). Key values are masked except the last 4 characters. */
    @GetMapping("/keys")
    public ResponseEntity<List<Map<String, Object>>> listKeys() {
        List<Map<String, Object>> masked = keyRotation.listManagedKeys().stream()
                .map(this::maskKey)
                .collect(Collectors.toList());
        return ResponseEntity.ok(masked);
    }

    public record AddKeyRequest(String provider, String keyValue, String label) {}

    @PostMapping("/keys")
    public ResponseEntity<?> addKey(@RequestBody AddKeyRequest request) {
        if (request.provider() == null || !List.of("gemini", "groq").contains(request.provider())) {
            return ResponseEntity.badRequest().body(Map.of("error", "provider must be 'gemini' or 'groq'"));
        }
        try {
            ApiKeyEntry saved = keyRotation.addKey(request.provider(), request.keyValue(), request.label());
            return ResponseEntity.ok(maskKey(saved));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/keys/{id}")
    public ResponseEntity<Void> removeKey(@PathVariable String id) {
        keyRotation.removeKey(id);
        return ResponseEntity.noContent().build();
    }

    public record SetKeyEnabledRequest(boolean enabled) {}

    @PutMapping("/keys/{id}")
    public ResponseEntity<Void> setKeyEnabled(@PathVariable String id, @RequestBody SetKeyEnabledRequest request) {
        keyRotation.setKeyEnabled(id, request.enabled());
        return ResponseEntity.noContent().build();
    }

    /** Force the current key for a provider into cooldown and rotate to the next one, without
     *  needing a real 429 first — useful when an admin knows a key is about to be revoked. */
    @PostMapping("/providers/{name}/rotate")
    public ResponseEntity<Void> forceRotate(@PathVariable String name) {
        keyRotation.forceRotate(name);
        return ResponseEntity.noContent().build();
    }

    private Map<String, Object> maskKey(ApiKeyEntry entry) {
        String raw = entry.getKeyValue();
        String masked = raw == null || raw.length() <= 4
                ? "****"
                : "****" + raw.substring(raw.length() - 4);
        return Map.of(
                "id", entry.getId(),
                "provider", entry.getProvider(),
                "label", entry.getLabel() != null ? entry.getLabel() : "",
                "enabled", entry.isEnabled(),
                "maskedKey", masked,
                "addedAt", entry.getAddedAt());
    }
}
