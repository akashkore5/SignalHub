package com.khetisetu.event.notifications.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.khetisetu.event.notifications.model.NotificationTemplateDoc;
import com.khetisetu.event.notifications.model.Tenant;
import com.khetisetu.event.notifications.service.EmailTemplateRenderer.RenderedEmail;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.IContext;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EmailTemplateRendererTest {

    @Mock
    private TemplateStore templateStore;

    @Mock
    private TemplateEngine templateEngine;

    private EmailTemplateRenderer renderer;
    private Tenant tenant;

    @BeforeEach
    void setUp() {
        renderer = new EmailTemplateRenderer(templateStore, templateEngine, new ObjectMapper());

        tenant = new Tenant();
        tenant.setId("khetisetu");
        tenant.setName("KhetiSetu");
        tenant.setSiteUrl("https://khetisetu.com");

        when(templateStore.findContent(any(), any(), any(), any())).thenReturn(Optional.empty());
        when(templateStore.findActiveLayout(any(), any())).thenReturn(Optional.empty());
        when(templateEngine.process(anyString(), any(IContext.class))).thenReturn("<html>file</html>");
    }

    // ---- DB templates

    @Test
    void dbTemplateIsFilledAndWrappedInTheActiveLayout() {
        givenDbTemplate("New booking for {{equipmentName}}", "<p>Hi {{ownerName}}, {{equipmentName}} was booked.</p>");
        givenActiveLayout("<header>{{tenantName}}</header>{{{content}}}<footer>{{year}}</footer>");

        RenderedEmail email = renderer.render(tenant, "equipment_booking_created_owner", "en",
                Map.of("equipmentName", "John's Tractor", "ownerName", "Suresh"));

        assertEquals("New booking for John's Tractor", email.subject());
        assertTrue(email.html().startsWith("<header>KhetiSetu</header><p>Hi Suresh, John&#39;s Tractor was booked.</p>"));
        assertFalse(email.html().contains("{{"));
        assertTrue(email.missingPlaceholders().isEmpty());
        verifyNoInteractions(templateEngine);
    }

    @Test
    void viewButtonGoesToTheNotificationPageInTheApp() {
        givenDbTemplate("S", "<a href=\"{{notificationUrl}}\">View booking</a>");

        RenderedEmail email = renderer.render(tenant, "x", "en", Map.of("notificationId", "6b0bcec78577f3ac4067bbed"));

        assertTrue(email.html().contains("href=\"https://khetisetu.com/profile/notifications/6b0bcec78577f3ac4067bbed\""));
    }

    @Test
    void fileTemplatesAlsoGetTheNotificationUrl() {
        renderer.render(tenant, "booking_status_email", "en", Map.of("notificationId", "N1"));

        verify(templateEngine).process(eq("en/booking_status_email"),
                argThat((IContext context) -> "https://khetisetu.com/profile/notifications/N1"
                        .equals(context.getVariable("notificationUrl"))));
    }

    @Test
    void builtInLayoutIsUsedWhenTheTenantHasNoLayout() {
        givenDbTemplate("Subject", "<p>Body</p>");

        RenderedEmail email = renderer.render(tenant, "x", "en", Map.of());

        assertTrue(email.html().contains("<p>Body</p>"));
        assertTrue(email.html().contains("https://khetisetu.com/logo.png"));
    }

    @Test
    void builtInLayoutIsUsedWhenTheLayoutHasNoContentSlot() {
        givenDbTemplate("Subject", "<p>Body</p>");
        givenActiveLayout("<div>{{content}}</div>");

        RenderedEmail email = renderer.render(tenant, "x", "en", Map.of());

        assertTrue(email.html().contains("<p>Body</p>"));
        assertTrue(email.html().contains("<!DOCTYPE html>"));
    }

    @Test
    void subjectParamOverridesTheTemplateSubject() {
        givenDbTemplate("Template subject", "<p>Body</p>");

        RenderedEmail email = renderer.render(tenant, "x", "en", Map.of("subject", "Custom {{name}}", "name", "A"));

        assertEquals("Custom A", email.subject());
    }

    @Test
    void reportsMissingPlaceholders() {
        givenDbTemplate("{{jobTitle}}", "<p>{{wage}}</p>");

        RenderedEmail email = renderer.render(tenant, "x", "en", Map.of());

        assertEquals(java.util.Set.of("jobTitle", "wage"), email.missingPlaceholders());
    }

    // ---- File templates (old path)

    @Test
    void fileTemplateInTheUsersLanguageIsUsedWhenItExists() {
        renderer.render(tenant, "booking_created_email_owner", "hi", Map.of());

        verify(templateEngine).process(eq("hi/booking_created_email_owner"), any(IContext.class));
    }

    @Test
    void fallsBackToTheEnglishFileWhenTheLanguageHasNoHtml() {
        RenderedEmail email = renderer.render(tenant, "booking_created_email_owner", "kn",
                Map.of("resourceName", "equipment", "resourceId", "E1", "status", "PENDING"));

        verify(templateEngine).process(eq("en/booking_created_email_owner"), any(IContext.class));
        assertEquals("New equipment booking created ID: E1. Status: PENDING", email.subject());
        assertEquals("<html>file</html>", email.html());
    }

    @Test
    void unknownTemplateGetsATenantBrandedSubject() {
        RenderedEmail email = renderer.render(tenant, "no_such_template", "en", Map.of());

        assertEquals("KhetiSetu: no such template", email.subject());
    }

    // ---- Preview

    @Test
    void previewCanUseAnUnsavedLayout() {
        NotificationTemplateDoc layout = new NotificationTemplateDoc();
        layout.setBody("<main>{{{content}}}</main>");

        RenderedEmail email = renderer.renderPreview(tenant, "S", "<p>{{name}}</p>", "en", Map.of("name", "<b>"), layout);

        assertEquals("<main><p>&lt;b&gt;</p></main>", email.html());
    }

    private void givenDbTemplate(String subject, String body) {
        NotificationTemplateDoc doc = new NotificationTemplateDoc();
        doc.setSubject(subject);
        doc.setBody(body);
        when(templateStore.findContent(eq("khetisetu"), any(), eq("EMAIL"), any())).thenReturn(Optional.of(doc));
    }

    private void givenActiveLayout(String body) {
        NotificationTemplateDoc layout = new NotificationTemplateDoc();
        layout.setBody(body);
        when(templateStore.findActiveLayout(eq("khetisetu"), any())).thenReturn(Optional.of(layout));
    }
}
