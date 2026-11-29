package com.khetisetu.event.notifications.service;

import com.khetisetu.event.notifications.model.NotificationTemplateDoc;
import com.khetisetu.event.notifications.repository.NotificationTemplateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TemplateStoreTest {

    private static final String NAME = "equipment_booking_created_owner";

    @Mock
    private NotificationTemplateRepository repository;

    @Mock
    private TenantService tenantService;

    private TemplateStore store;

    @BeforeEach
    void setUp() {
        when(tenantService.defaultTenantId()).thenReturn("khetisetu");
        when(repository.findEnabledContent(anyString(), anyString(), anyString(), anyString())).thenReturn(List.of());
        store = new TemplateStore(repository, tenantService);
    }

    @Test
    void returnsTheUsersLanguageWhenItExists() {
        when(repository.findEnabledContent("khetisetu", NAME, "EMAIL", "hi")).thenReturn(List.of(content("hi")));

        assertEquals("hi", store.findContent("khetisetu", NAME, "EMAIL", "hi").orElseThrow().getLanguage());
    }

    @Test
    void fallsBackToEnglish() {
        when(repository.findEnabledContent("khetisetu", NAME, "EMAIL", "en")).thenReturn(List.of(content("en")));

        assertEquals("en", store.findContent("khetisetu", NAME, "EMAIL", "kn").orElseThrow().getLanguage());
    }

    @Test
    void emptyWhenNoLanguageExists_soTheFileTemplateIsUsed() {
        assertTrue(store.findContent("khetisetu", NAME, "EMAIL", "ta").isEmpty());
    }

    @Test
    void legacyHindiCodeIsNormalised() {
        when(repository.findEnabledContent("khetisetu", NAME, "EMAIL", "hi")).thenReturn(List.of(content("hi")));

        assertTrue(store.findContent("khetisetu", NAME, "EMAIL", "hn").isPresent());
    }

    @Test
    void missingTenantMeansDefaultTenant() {
        when(repository.findEnabledContent("khetisetu", NAME, "EMAIL", "en")).thenReturn(List.of(content("en")));

        assertTrue(store.findContent(null, NAME, "EMAIL", "en").isPresent());
    }

    @Test
    void resultsAreCached_includingNotFound() {
        store.findContent("khetisetu", NAME, "EMAIL", "en");
        store.findContent("khetisetu", NAME, "EMAIL", "en");

        verify(repository, times(1)).findEnabledContent("khetisetu", NAME, "EMAIL", "en");
    }

    @Test
    void clearCacheForcesAReload() {
        store.findContent("khetisetu", NAME, "EMAIL", "en");
        store.clearCache();
        store.findContent("khetisetu", NAME, "EMAIL", "en");

        verify(repository, times(2)).findEnabledContent("khetisetu", NAME, "EMAIL", "en");
    }

    @Test
    void mongoFailureDoesNotThrow() {
        when(repository.findEnabledContent(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new RuntimeException("Mongo is down"));

        assertTrue(store.findContent("khetisetu", NAME, "EMAIL", "en").isEmpty());
    }

    @Test
    void blankNameFindsNothingWithoutQueryingMongo() {
        assertTrue(store.findContent("khetisetu", " ", "EMAIL", "en").isEmpty());
        verifyNoInteractions(repository);
    }

    @Test
    void findsTheActiveLayout() {
        NotificationTemplateDoc layout = new NotificationTemplateDoc();
        layout.setName("default");
        layout.setLanguage("en");
        layout.setDefaultLayout(true);
        when(repository.findEnabledLayouts("khetisetu")).thenReturn(List.of(layout));

        assertEquals("default", store.findActiveLayout("khetisetu", "mr").orElseThrow().getName());
    }

    private static NotificationTemplateDoc content(String language) {
        NotificationTemplateDoc doc = new NotificationTemplateDoc();
        doc.setKind(NotificationTemplateDoc.KIND_CONTENT);
        doc.setName(NAME);
        doc.setChannel("EMAIL");
        doc.setLanguage(language);
        return doc;
    }
}
