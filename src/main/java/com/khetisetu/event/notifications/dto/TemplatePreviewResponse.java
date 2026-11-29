package com.khetisetu.event.notifications.dto;

import java.util.Set;

/**
 * What the template looks like with the sample values filled in.
 *
 * @param subject             email subject / push title
 * @param html                full email HTML (EMAIL and LAYOUT only)
 * @param text                plain text (SMS and PUSH only)
 * @param missingPlaceholders placeholders used in the template that got no sample value
 */
public record TemplatePreviewResponse(
        String subject,
        String html,
        String text,
        Set<String> missingPlaceholders) {
}
