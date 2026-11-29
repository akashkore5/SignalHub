package com.khetisetu.event.notifications.util;

import com.khetisetu.event.notifications.model.NotificationTemplateDoc;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LayoutSelectorTest {

    private static final Instant NOW = Instant.parse("2026-10-30T10:00:00Z");

    @Test
    void usesDefaultWhenNothingIsScheduled() {
        var layouts = List.of(defaultLayout("en"));

        assertEquals("default", LayoutSelector.pick(layouts, "en", NOW).orElseThrow().getName());
    }

    @Test
    void scheduledLayoutWinsInsideItsWindow() {
        var layouts = List.of(
                defaultLayout("en"),
                scheduled("diwali", "en", "2026-10-25T00:00:00Z", "2026-11-05T00:00:00Z"));

        assertEquals("diwali", LayoutSelector.pick(layouts, "en", NOW).orElseThrow().getName());
    }

    @Test
    void ignoresEndedAndFutureLayouts() {
        var layouts = List.of(
                defaultLayout("en"),
                scheduled("holi", "en", "2026-03-01T00:00:00Z", "2026-03-10T00:00:00Z"),
                scheduled("christmas", "en", "2026-12-20T00:00:00Z", "2026-12-31T00:00:00Z"));

        assertEquals("default", LayoutSelector.pick(layouts, "en", NOW).orElseThrow().getName());
    }

    @Test
    void noEndDateMeansActiveUntilSwitchedOff() {
        var layouts = List.of(defaultLayout("en"), scheduled("offer", "en", "2026-10-01T00:00:00Z", null));

        assertEquals("offer", LayoutSelector.pick(layouts, "en", NOW).orElseThrow().getName());
    }

    @Test
    void mostRecentlyStartedLayoutWinsWhenTwoOverlap() {
        var layouts = List.of(
                scheduled("kharif-sale", "en", "2026-10-01T00:00:00Z", "2026-11-30T00:00:00Z"),
                scheduled("diwali", "en", "2026-10-25T00:00:00Z", "2026-11-05T00:00:00Z"));

        assertEquals("diwali", LayoutSelector.pick(layouts, "en", NOW).orElseThrow().getName());
    }

    @Test
    void picksTheUsersLanguageCopy() {
        var layouts = List.of(defaultLayout("en"), defaultLayout("hi"));

        assertEquals("hi", LayoutSelector.pick(layouts, "hi", NOW).orElseThrow().getLanguage());
    }

    @Test
    void englishOnlyFestivalLayoutIsStillUsedForHindiUsers() {
        var layouts = List.of(
                defaultLayout("en"),
                defaultLayout("hi"),
                scheduled("diwali", "en", "2026-10-25T00:00:00Z", "2026-11-05T00:00:00Z"));

        NotificationTemplateDoc picked = LayoutSelector.pick(layouts, "hi", NOW).orElseThrow();

        assertEquals("diwali", picked.getName());
        assertEquals("en", picked.getLanguage());
    }

    @Test
    void emptyWhenThereAreNoLayouts() {
        assertTrue(LayoutSelector.pick(List.of(), "en", NOW).isEmpty());
        assertTrue(LayoutSelector.pick(null, "en", NOW).isEmpty());
    }

    private static NotificationTemplateDoc defaultLayout(String language) {
        NotificationTemplateDoc layout = layout("default", language);
        layout.setDefaultLayout(true);
        return layout;
    }

    private static NotificationTemplateDoc scheduled(String name, String language, String from, String to) {
        NotificationTemplateDoc layout = layout(name, language);
        layout.setActiveFrom(Instant.parse(from));
        layout.setActiveTo(to == null ? null : Instant.parse(to));
        return layout;
    }

    private static NotificationTemplateDoc layout(String name, String language) {
        NotificationTemplateDoc layout = new NotificationTemplateDoc();
        layout.setKind(NotificationTemplateDoc.KIND_LAYOUT);
        layout.setName(name);
        layout.setLanguage(language);
        layout.setBody("<div>{{{content}}}</div>");
        return layout;
    }
}
