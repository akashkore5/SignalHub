package com.khetisetu.event.notifications.controller;

import com.khetisetu.event.notifications.dto.TemplatePreviewRequest;
import com.khetisetu.event.notifications.dto.TemplatePreviewResponse;
import com.khetisetu.event.notifications.model.NotificationTemplateDoc;
import com.khetisetu.event.notifications.model.Tenant;
import com.khetisetu.event.notifications.service.EmailTemplateRenderer;
import com.khetisetu.event.notifications.service.EmailTemplateRenderer.RenderedEmail;
import com.khetisetu.event.notifications.service.TemplateStore;
import com.khetisetu.event.notifications.service.TenantService;
import com.khetisetu.event.notifications.util.PlaceholderRenderer;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.khetisetu.event.notifications.model.NotificationTemplateDoc.CHANNEL_EMAIL;
import static com.khetisetu.event.notifications.model.NotificationTemplateDoc.KIND_CONTENT;
import static com.khetisetu.event.notifications.model.NotificationTemplateDoc.KIND_LAYOUT;

/**
 * Shows what a template will look like, using sample values. Rendering goes
 * through the same code as a real send, so the preview matches the real email.
 *
 * <p>Called by the KhetiSetu admin dashboard (via the KhetiSetu backend).
 * Under /api/v1, so ApiKeyAuthFilter already requires X-API-Key.
 */
@RestController
@RequestMapping("/api/v1/templates")
@RequiredArgsConstructor
public class TemplatePreviewController {

    /** Shown inside a layout when previewing the layout itself. */
    private static final String SAMPLE_CONTENT = """
            <h3>Sample email</h3>
            <p>This is where each email's own content appears.</p>
            """;

    private final TenantService tenantService;
    private final TemplateStore templateStore;
    private final EmailTemplateRenderer emailTemplateRenderer;

    @PostMapping("/preview")
    public ResponseEntity<?> preview(@RequestBody TemplatePreviewRequest request) {
        Optional<Tenant> tenant = tenantService.find(request.tenantId());
        if (tenant.isEmpty()) {
            return badRequest("Unknown tenant: " + request.tenantId());
        }

        NotificationTemplateDoc saved = null;
        if (request.templateId() != null && !request.templateId().isBlank()) {
            saved = templateStore.findById(request.templateId()).orElse(null);
            if (saved == null) {
                return ResponseEntity.notFound().build();
            }
        }

        String kind = firstNonBlank(request.kind(), saved != null ? saved.getKind() : null, KIND_CONTENT);
        String channel = firstNonBlank(request.channel(), saved != null ? saved.getChannel() : null, CHANNEL_EMAIL);
        String language = firstNonBlank(request.language(), saved != null ? saved.getLanguage() : null, "en");
        String subject = request.subject() != null ? request.subject() : (saved != null ? saved.getSubject() : "");
        String body = request.body() != null ? request.body() : (saved != null ? saved.getBody() : "");
        Map<String, String> params = request.params() != null ? request.params() : Map.of();

        if (KIND_LAYOUT.equals(kind)) {
            return previewLayout(tenant.get(), body, language, params);
        }
        if (CHANNEL_EMAIL.equals(channel)) {
            RenderedEmail email = emailTemplateRenderer.renderPreview(tenant.get(), subject, body, language, params, null);
            return ResponseEntity.ok(new TemplatePreviewResponse(email.subject(), email.html(), null, email.missingPlaceholders()));
        }
        return previewText(subject, body, params);
    }

    /** A layout is previewed with sample content in its {{{content}}} slot. */
    private ResponseEntity<?> previewLayout(Tenant tenant, String layoutBody, String language, Map<String, String> params) {
        if (!PlaceholderRenderer.hasRawPlaceholder(layoutBody, "content")) {
            return badRequest("A layout must contain {{{content}}} where the email goes");
        }
        NotificationTemplateDoc layout = new NotificationTemplateDoc();
        layout.setBody(layoutBody);

        RenderedEmail email = emailTemplateRenderer.renderPreview(tenant, "Layout preview", SAMPLE_CONTENT, language, params, layout);
        return ResponseEntity.ok(new TemplatePreviewResponse(email.subject(), email.html(), null, Set.of()));
    }

    /** SMS and push are plain text: nothing is escaped. */
    private ResponseEntity<?> previewText(String subject, String body, Map<String, String> params) {
        Set<String> missing = new LinkedHashSet<>();
        missing.addAll(PlaceholderRenderer.findMissing(subject, params));
        missing.addAll(PlaceholderRenderer.findMissing(body, params));

        return ResponseEntity.ok(new TemplatePreviewResponse(
                PlaceholderRenderer.renderText(subject, params),
                null,
                PlaceholderRenderer.renderText(body, params),
                missing));
    }

    private static ResponseEntity<Map<String, String>> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of("error", message));
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
