package com.khetisetu.event.notifications.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.khetisetu.event.notifications.model.NotificationTemplateDoc;
import com.khetisetu.event.notifications.model.Tenant;
import com.khetisetu.event.notifications.util.LanguageCodes;
import com.khetisetu.event.notifications.util.PlaceholderRenderer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.time.Instant;
import java.time.Year;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static com.khetisetu.event.notifications.model.NotificationTemplateDoc.CHANNEL_EMAIL;

/**
 * Builds the subject and HTML of an email.
 *
 * <ol>
 *   <li><b>Admin template in Mongo</b> (user's language, else English):
 *       placeholders filled, then wrapped in the active layout.</li>
 *   <li><b>Otherwise the Thymeleaf files</b> in {@code resources/templates}
 *       (user's language, else English), exactly as before.</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EmailTemplateRenderer {

    public record RenderedEmail(String subject, String html, Set<String> missingPlaceholders) {
    }

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter
            .ofPattern("dd MMM yyyy, hh:mm a")
            .withZone(ZoneId.of("Asia/Kolkata")); // Indian time: the server itself runs in UTC

    private final TemplateStore templateStore;
    private final TemplateEngine templateEngine;
    private final ObjectMapper objectMapper;

    /** language_templateName -> raw subject from notification_templates.json */
    private final Map<String, String> fileSubjectCache = new ConcurrentHashMap<>();

    /** App page that shows one notification: siteUrl + this + notificationId. */
    @Value("${notifications.view-path:/profile/notifications/}")
    private String notificationViewPath = "/profile/notifications/";

    public RenderedEmail render(Tenant tenant, String templateName, String language, Map<String, String> params) {
        String userLanguage = LanguageCodes.normalize(language);

        Optional<NotificationTemplateDoc> dbTemplate =
                templateStore.findContent(tenant.getId(), templateName, CHANNEL_EMAIL, userLanguage);

        if (dbTemplate.isPresent()) {
            RenderedEmail email = renderWithLayout(tenant, dbTemplate.get().getSubject(), dbTemplate.get().getBody(),
                    userLanguage, params, null);
            if (!email.missingPlaceholders().isEmpty()) {
                log.warn("Template {} ({}) has no value for {}", templateName, userLanguage, email.missingPlaceholders());
            }
            return email;
        }
        return renderFromFiles(tenant, templateName, userLanguage, params);
    }

    /**
     * Admin preview: renders an unsaved subject/body exactly like a real send.
     *
     * @param layoutOverride a layout to preview instead of the active one; null = the active one
     */
    public RenderedEmail renderPreview(Tenant tenant, String subject, String body, String language,
                                       Map<String, String> params, NotificationTemplateDoc layoutOverride) {
        return renderWithLayout(tenant, subject, body, LanguageCodes.normalize(language), params, layoutOverride);
    }

    // ---------------------------------------------------------------- DB templates

    private RenderedEmail renderWithLayout(Tenant tenant, String subjectTemplate, String bodyTemplate,
                                           String language, Map<String, String> params,
                                           NotificationTemplateDoc layoutOverride) {
        Map<String, String> values = sharedValues(tenant, params);

        String rawSubject = subjectFromParamsOr(params, subjectTemplate);
        String subject = PlaceholderRenderer.renderText(rawSubject, values);
        String content = PlaceholderRenderer.renderHtml(bodyTemplate, values);

        Map<String, String> layoutValues = new HashMap<>(values);
        layoutValues.put("content", content);
        String html = PlaceholderRenderer.renderHtml(chooseLayoutHtml(tenant, language, layoutOverride), layoutValues);

        Set<String> missing = new LinkedHashSet<>();
        missing.addAll(PlaceholderRenderer.findMissing(rawSubject, values));
        missing.addAll(PlaceholderRenderer.findMissing(bodyTemplate, values));

        return new RenderedEmail(subject, html, missing);
    }

    private String chooseLayoutHtml(Tenant tenant, String language, NotificationTemplateDoc layoutOverride) {
        String layoutHtml = layoutOverride != null
                ? layoutOverride.getBody()
                : templateStore.findActiveLayout(tenant.getId(), language)
                        .map(NotificationTemplateDoc::getBody)
                        .orElse(BuiltInEmailLayout.HTML);

        if (!PlaceholderRenderer.hasRawPlaceholder(layoutHtml, "content")) {
            log.error("Layout for tenant {} has no {{{content}}} slot; using the built-in layout", tenant.getId());
            return BuiltInEmailLayout.HTML;
        }
        return layoutHtml;
    }

    /** Values every email can use. Values sent by the producer win over these. */
    private Map<String, String> sharedValues(Tenant tenant, Map<String, String> params) {
        Map<String, String> values = new HashMap<>();
        values.put("tenantName", tenant.getName());
        values.put("siteUrl", tenant.getSiteUrl());
        values.put("logoUrl", logoUrlOf(tenant));
        values.put("year", String.valueOf(Year.now().getValue()));
        values.put("createdDate", DATE_FORMATTER.format(Instant.now()));
        if (params != null) {
            values.putAll(params);
        }
        values.putIfAbsent("notificationUrl", notificationUrlOf(tenant, values.get("notificationId")));
        return values;
    }

    /**
     * Link for the email's "View" button: this notification's page in the app,
     * e.g. https://khetisetu.com/profile/notifications/6b0bcec78577f3ac4067bbed.
     * The page loads it with GET /api/notifications/{id} after the user logs in.
     * Without an id (admin preview) it points at the notifications list.
     */
    String notificationUrlOf(Tenant tenant, String notificationId) {
        String siteUrl = tenant.getSiteUrl() != null ? tenant.getSiteUrl() : "";
        return siteUrl + notificationViewPath + (notificationId != null ? notificationId : "");
    }

    private static String logoUrlOf(Tenant tenant) {
        if (tenant.getLogoUrl() != null && !tenant.getLogoUrl().isBlank()) {
            return tenant.getLogoUrl();
        }
        return tenant.getSiteUrl() != null ? tenant.getSiteUrl() + "/logo.png" : "";
    }

    // ---------------------------------------------------------------- file templates (old path)

    private RenderedEmail renderFromFiles(Tenant tenant, String templateName, String language, Map<String, String> params) {
        String fileLanguage = htmlFileExists(language, templateName) ? language : LanguageCodes.DEFAULT;
        if (!fileLanguage.equals(language)) {
            log.info("No {} HTML file for template {}; using English", language, templateName);
        }

        Context context = new Context(Locale.forLanguageTag(fileLanguage));
        if (params != null) {
            params.forEach(context::setVariable);
        }
        context.setVariable("createdDate", DATE_FORMATTER.format(Instant.now()));
        context.setVariable("year", Year.now().getValue());
        if (params == null || !params.containsKey("notificationUrl")) {
            context.setVariable("notificationUrl",
                    notificationUrlOf(tenant, params != null ? params.get("notificationId") : null));
        }

        String html;
        try {
            html = templateEngine.process(fileLanguage + "/" + templateName, context);
        } catch (Exception e) {
            log.error("Failed to render email template: {} for language: {}", templateName, fileLanguage, e);
            throw new RuntimeException("Email template rendering failed: " + templateName, e);
        }

        String rawSubject = subjectFromParamsOr(params, fileSubject(tenant, templateName, language));
        String subject = PlaceholderRenderer.renderText(rawSubject, params);
        return new RenderedEmail(subject, html, Set.of());
    }

    private static boolean htmlFileExists(String language, String templateName) {
        return new ClassPathResource("templates/" + language + "/" + templateName + ".html").exists();
    }

    /** Subject from notification_templates.json: user's language, else English, else the template name. */
    private String fileSubject(Tenant tenant, String templateName, String language) {
        return subjectFromJson(templateName, language)
                .or(() -> subjectFromJson(templateName, LanguageCodes.DEFAULT))
                .orElseGet(() -> tenant.getName() + ": " + templateName.replace("_", " "));
    }

    private Optional<String> subjectFromJson(String templateName, String language) {
        String cacheKey = language + "_" + templateName;
        String cached = fileSubjectCache.get(cacheKey);
        if (cached != null) {
            return Optional.of(cached);
        }

        ClassPathResource resource = new ClassPathResource("templates/" + language + "/notification_templates.json");
        if (!resource.exists()) {
            return Optional.empty();
        }
        try {
            JsonNode root = objectMapper.readTree(resource.getInputStream());
            for (JsonNode node : root) {
                if (templateName.equals(node.path("name").asText()) && node.hasNonNull("subject")) {
                    String subject = node.get("subject").asText();
                    fileSubjectCache.put(cacheKey, subject);
                    return Optional.of(subject);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to load subject from JSON mapping for {} (lang: {})", templateName, language);
        }
        return Optional.empty();
    }

    /** A producer can force the subject by sending a "subject" param (old behaviour, kept). */
    private static String subjectFromParamsOr(Map<String, String> params, String fallback) {
        if (params != null && params.get("subject") != null) {
            return params.get("subject");
        }
        return fallback;
    }
}
