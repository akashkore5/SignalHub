package com.khetisetu.event.agnexus.llm;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * An admin-added API key for an LLM provider, supplementing the env-configured
 * {@code llm.<provider>.api.keys} list. Lets ops add/remove keys at runtime (new quota,
 * revoked key) without a redeploy. The raw key value is stored as-is, matching this
 * repo's existing practice of keeping third-party credentials in plain config (e.g. the
 * Firebase private key already committed in application.properties) — not ideal, but
 * consistent, and this collection is never exposed to any endpoint without the admin
 * X-API-Key gate.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "llm_api_keys")
public class ApiKeyEntry {

    @Id
    private String id;

    @Indexed
    private String provider; // "gemini" | "groq"

    private String keyValue;

    /** Admin-facing label, e.g. "Akash's personal key" — never the raw key itself. */
    private String label;

    @Builder.Default
    private boolean enabled = true;

    @Builder.Default
    private Instant addedAt = Instant.now();
}
