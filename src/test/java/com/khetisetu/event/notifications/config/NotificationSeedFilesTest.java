package com.khetisetu.event.notifications.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.khetisetu.event.notifications.util.PlaceholderRenderer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks the seed files in resources/notification-seed/khetisetu:
 * every template exists in every language, uses only the placeholders it declares,
 * and renders with no {{...}} left over.
 */
class NotificationSeedFilesTest {

    private static final String ROOT = "notification-seed/khetisetu/";
    private static final List<String> LANGUAGES = List.of("en", "hi", "mr", "kn", "ta", "te");

    /** Values every email gets from EmailTemplateRenderer. */
    private static final Set<String> SHARED_EMAIL_VALUES = Set.of(
            "tenantName", "siteUrl", "logoUrl", "year", "createdDate", "recipientEmail", "notificationId", "notificationUrl");

    private static final ObjectMapper JSON = new ObjectMapper();
    private static JsonNode manifest;

    @BeforeAll
    static void readManifest() throws IOException {
        manifest = JSON.readTree(read(ROOT + "templates.json"));
    }

    @Test
    void manifestCoversAllSixLanguages() {
        List<String> languages = new ArrayList<>();
        manifest.get("languages").forEach(node -> languages.add(node.asText()));

        assertEquals(LANGUAGES, languages);
    }

    @Test
    void everyTemplateExistsInEveryLanguage() {
        List<String> missing = new ArrayList<>();
        for (String language : LANGUAGES) {
            for (JsonNode template : manifest.get("templates")) {
                String path = bodyPath(language, template);
                if (!new ClassPathResource(path).exists()) {
                    missing.add(path);
                }
            }
        }
        assertTrue(missing.isEmpty(), "Missing seed files: " + missing);
    }

    @Test
    void everyEmailHasASubjectInEveryLanguage() throws IOException {
        for (String language : LANGUAGES) {
            JsonNode subjects = JSON.readTree(read(ROOT + language + "/subjects.json"));
            for (JsonNode template : manifest.get("templates")) {
                if ("EMAIL".equals(template.path("channel").asText())) {
                    String name = template.get("name").asText();
                    assertFalse(subjects.path(name).asText().isBlank(), language + " has no subject for " + name);
                }
            }
        }
    }

    @Test
    void templatesOnlyUseTheirDeclaredPlaceholders() throws IOException {
        List<String> problems = new ArrayList<>();
        for (String language : LANGUAGES) {
            JsonNode subjects = JSON.readTree(read(ROOT + language + "/subjects.json"));
            for (JsonNode template : manifest.get("templates")) {
                String name = template.get("name").asText();
                Set<String> allowed = new HashSet<>(SHARED_EMAIL_VALUES);
                template.get("placeholders").forEach(node -> allowed.add(node.asText()));

                String text = subjects.path(name).asText("") + "\n" + read(bodyPath(language, template));
                Set<String> used = PlaceholderRenderer.findMissing(text, Map.of());
                used.removeAll(allowed);
                if (!used.isEmpty()) {
                    problems.add(language + "/" + name + " uses undeclared " + used);
                }
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    @Test
    void everythingRendersWithNothingLeftOver() throws IOException {
        for (String language : LANGUAGES) {
            for (JsonNode template : manifest.get("templates")) {
                Map<String, String> sample = new HashMap<>();
                template.get("placeholders").forEach(node -> sample.put(node.asText(), "x"));
                SHARED_EMAIL_VALUES.forEach(name -> sample.put(name, "x"));

                String rendered = PlaceholderRenderer.renderHtml(read(bodyPath(language, template)), sample);

                assertFalse(rendered.contains("{{"), language + "/" + template.get("name").asText());
                assertFalse(rendered.contains("}}"), language + "/" + template.get("name").asText());
            }
        }
    }

    @Test
    void layoutsHaveAContentSlot() throws IOException {
        for (String language : LANGUAGES) {
            for (JsonNode template : manifest.get("templates")) {
                if ("LAYOUT".equals(template.get("kind").asText())) {
                    assertTrue(PlaceholderRenderer.hasRawPlaceholder(read(bodyPath(language, template)), "content"),
                            language + " layout " + template.get("name").asText());
                }
            }
        }
    }

    @Test
    void exactlyOneDefaultLayout() {
        int defaults = 0;
        for (JsonNode template : manifest.get("templates")) {
            if (template.path("defaultLayout").asBoolean(false)) {
                defaults++;
            }
        }
        assertEquals(1, defaults);
    }

    private static String bodyPath(String language, JsonNode template) {
        String kind = template.get("kind").asText();
        String channel = template.path("channel").asText("");
        String name = template.get("name").asText();
        if ("LAYOUT".equals(kind)) {
            return ROOT + language + "/layouts/" + name + ".html";
        }
        if ("EMAIL".equals(channel)) {
            return ROOT + language + "/email/" + name + ".html";
        }
        return ROOT + language + "/" + channel.toLowerCase() + "/" + name + ".txt";
    }

    private static String read(String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
