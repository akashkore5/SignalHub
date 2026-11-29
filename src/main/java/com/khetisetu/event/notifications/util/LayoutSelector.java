package com.khetisetu.event.notifications.util;

import com.khetisetu.event.notifications.model.NotificationTemplateDoc;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Decides which email layout to use right now.
 *
 * <ol>
 *   <li>A scheduled layout (festival, offer) whose window contains now.
 *       If several overlap, the one that started most recently wins.</li>
 *   <li>Otherwise the tenant's default layout.</li>
 * </ol>
 *
 * Then it takes that layout's copy in the user's language, else the English copy.
 * The choice is made by layout <i>name</i>, so a Diwali layout that exists only
 * in English is still used for Hindi users.
 */
public final class LayoutSelector {

    private LayoutSelector() {
    }

    /** @param layouts all enabled layouts of one tenant, in any language */
    public static Optional<NotificationTemplateDoc> pick(List<NotificationTemplateDoc> layouts,
                                                         String language,
                                                         Instant now) {
        if (layouts == null || layouts.isEmpty()) {
            return Optional.empty();
        }
        return pickActiveLayoutName(layouts, now)
                .flatMap(name -> pickLanguageCopy(layouts, name, language));
    }

    static Optional<String> pickActiveLayoutName(List<NotificationTemplateDoc> layouts, Instant now) {
        Optional<NotificationTemplateDoc> scheduled = layouts.stream()
                .filter(layout -> isScheduledAt(layout, now))
                .max(Comparator.comparing(NotificationTemplateDoc::getActiveFrom));
        if (scheduled.isPresent()) {
            return scheduled.map(NotificationTemplateDoc::getName);
        }

        return layouts.stream()
                .filter(NotificationTemplateDoc::isDefaultLayout)
                .map(NotificationTemplateDoc::getName)
                .findFirst();
    }

    /** activeFrom ≤ now ≤ activeTo. No activeTo means "until switched off". */
    static boolean isScheduledAt(NotificationTemplateDoc layout, Instant now) {
        if (layout.getActiveFrom() == null) {
            return false;
        }
        boolean hasStarted = !now.isBefore(layout.getActiveFrom());
        boolean hasNotEnded = layout.getActiveTo() == null || !now.isAfter(layout.getActiveTo());
        return hasStarted && hasNotEnded;
    }

    static Optional<NotificationTemplateDoc> pickLanguageCopy(List<NotificationTemplateDoc> layouts,
                                                             String name,
                                                             String language) {
        List<NotificationTemplateDoc> copies = layouts.stream()
                .filter(layout -> name.equals(layout.getName()))
                .toList();

        return findLanguage(copies, language)
                .or(() -> findLanguage(copies, LanguageCodes.DEFAULT))
                .or(() -> copies.stream().findFirst());
    }

    private static Optional<NotificationTemplateDoc> findLanguage(List<NotificationTemplateDoc> copies, String language) {
        return copies.stream()
                .filter(layout -> language != null && language.equals(layout.getLanguage()))
                .findFirst();
    }
}
