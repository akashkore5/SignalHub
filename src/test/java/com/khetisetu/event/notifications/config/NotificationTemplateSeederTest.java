package com.khetisetu.event.notifications.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.khetisetu.event.notifications.config.NotificationTemplateSeeder.SeedResult;
import com.khetisetu.event.notifications.model.NotificationTemplateDoc;
import com.khetisetu.event.notifications.repository.NotificationTemplateRepository;
import com.khetisetu.event.notifications.service.TemplateStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NotificationTemplateSeederTest {
    // 102 = every template in templates.json x six languages (66 before the
    // six marketplace order emails of 2026-12-27).

    /** 1 layout + 6 emails + 4 SMS, in 6 languages. */
    private static final int ALL_SEED_TEMPLATES = 11 * 6;

    @Mock
    private NotificationTemplateRepository repository;

    @Mock
    private TemplateStore templateStore;

    private NotificationTemplateSeeder seeder;

    @BeforeEach
    void setUp() {
        seeder = new NotificationTemplateSeeder(repository, templateStore, new ObjectMapper());
    }

    @Test
    void insertsEverythingIntoAnEmptyDatabase() throws Exception {
        SeedResult result = seeder.seedTenant("khetisetu");

        assertEquals(new SeedResult(ALL_SEED_TEMPLATES, 0, 0), result);
        verify(repository, times(ALL_SEED_TEMPLATES)).insert(any(NotificationTemplateDoc.class));
    }

    @Test
    void neverOverwritesWhatIsAlreadyThere() throws Exception {
        when(repository.existsByTenantIdAndKindAndNameAndChannelAndLanguage(any(), any(), any(), any(), any()))
                .thenReturn(true);

        SeedResult result = seeder.seedTenant("khetisetu");

        assertEquals(new SeedResult(0, ALL_SEED_TEMPLATES, 0), result);
        verify(repository, never()).insert(any(NotificationTemplateDoc.class));
        verify(repository, never()).save(any(NotificationTemplateDoc.class));
    }

    @Test
    void anotherInstanceInsertingFirstCountsAsAlreadyPresent() throws Exception {
        when(repository.insert(any(NotificationTemplateDoc.class))).thenThrow(new DuplicateKeyException("dup"));

        SeedResult result = seeder.seedTenant("khetisetu");

        assertEquals(new SeedResult(0, ALL_SEED_TEMPLATES, 0), result);
    }

    @Test
    void savedDocumentsAreComplete() throws Exception {
        seeder.seedTenant("khetisetu");

        ArgumentCaptor<NotificationTemplateDoc> saved = ArgumentCaptor.forClass(NotificationTemplateDoc.class);
        verify(repository, atLeastOnce()).insert(saved.capture());
        List<NotificationTemplateDoc> docs = saved.getAllValues();

        NotificationTemplateDoc hindiOwnerEmail = docs.stream()
                .filter(d -> d.getName().equals("equipment_booking_created_owner") && d.getLanguage().equals("hi"))
                .findFirst().orElseThrow();
        assertEquals("khetisetu", hindiOwnerEmail.getTenantId());
        assertEquals("CONTENT", hindiOwnerEmail.getKind());
        assertEquals("EMAIL", hindiOwnerEmail.getChannel());
        assertEquals("{{equipmentName}} के लिए नया बुकिंग अनुरोध", hindiOwnerEmail.getSubject());
        assertTrue(hindiOwnerEmail.getBody().contains("{{confirmUrl}}"));
        assertFalse(hindiOwnerEmail.getBody().contains("\r"));
        assertTrue(hindiOwnerEmail.getPlaceholders().contains("equipmentName"));
        assertTrue(hindiOwnerEmail.isEnabled());
        assertEquals(1, hindiOwnerEmail.getVersion());
        assertEquals("seed", hindiOwnerEmail.getUpdatedBy());

        NotificationTemplateDoc englishLayout = docs.stream()
                .filter(d -> d.getKind().equals("LAYOUT") && d.getLanguage().equals("en"))
                .findFirst().orElseThrow();
        assertTrue(englishLayout.isDefaultLayout());
        assertNull(englishLayout.getChannel());
        assertTrue(englishLayout.getBody().contains("{{{content}}}"));

        NotificationTemplateDoc tamilSms = docs.stream()
                .filter(d -> "SMS".equals(d.getChannel()) && d.getLanguage().equals("ta"))
                .findFirst().orElseThrow();
        assertNull(tamilSms.getSubject());
        assertTrue(tamilSms.getBody().startsWith("KhetiSetu:"));
    }

    @Test
    void unknownTenantFailsLoudly() {
        assertThrows(java.io.IOException.class, () -> seeder.seedTenant("no-such-tenant"));
    }

    @Test
    void pathsFollowTheFolderLayout() {
        var layout = new NotificationTemplateSeeder.SeedTemplate("LAYOUT", "default", null, null, null, true);
        var email = new NotificationTemplateSeeder.SeedTemplate("CONTENT", "x", "EMAIL", null, null, false);
        var sms = new NotificationTemplateSeeder.SeedTemplate("CONTENT", "y", "SMS", null, null, false);

        assertEquals("notification-seed/khetisetu/hi/layouts/default.html", NotificationTemplateSeeder.bodyPath("khetisetu", "hi", layout));
        assertEquals("notification-seed/khetisetu/hi/email/x.html", NotificationTemplateSeeder.bodyPath("khetisetu", "hi", email));
        assertEquals("notification-seed/khetisetu/hi/sms/y.txt", NotificationTemplateSeeder.bodyPath("khetisetu", "hi", sms));
    }
}
