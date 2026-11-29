package com.khetisetu.event.notifications.dto;

import java.util.Map;

/**
 * Body of POST /api/v1/templates/preview.
 *
 * <p>Send a saved template's {@code templateId}, or {@code subject} + {@code body}
 * for unsaved edits, or both (then subject/body replace the saved ones).
 * Empty fields fall back to the saved template, then to EMAIL / CONTENT / en.
 *
 * @param tenantId   product, e.g. "khetisetu" (null = default tenant)
 * @param templateId id of a saved template (optional)
 * @param kind       CONTENT or LAYOUT
 * @param channel    EMAIL, SMS or PUSH
 * @param language   en, hi, mr, kn, ta, te
 * @param subject    subject / push title with {{placeholders}}
 * @param body       HTML or text with {{placeholders}}
 * @param params     sample values, e.g. {"equipmentName": "John's Tractor"}
 */
public record TemplatePreviewRequest(
        String tenantId,
        String templateId,
        String kind,
        String channel,
        String language,
        String subject,
        String body,
        Map<String, String> params) {
}
