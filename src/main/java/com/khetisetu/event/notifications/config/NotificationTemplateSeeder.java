package com.khetisetu.event.notifications.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.khetisetu.event.notifications.model.NotificationTemplateDoc;
import com.khetisetu.event.notifications.repository.NotificationTemplateRepository;
import com.khetisetu.event.notifications.service.TemplateStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.khetisetu.event.notifications.model.NotificationTemplateDoc.CHANNEL_EMAIL;
import static com.khetisetu.event.notifications.model.NotificationTemplateDoc.CHANNEL_SMS;
import static com.khetisetu.event.notifications.model.NotificationTemplateDoc.KIND_LAYOUT;

/**
 * Copies the starting templates from {@code resources/notification-seed/<tenant>/}
 * into Mongo on startup. See notification-seed/README.md for the folder layout.
 *
 * <p><b>Insert-only:</b> a template that already exists (same tenant, kind, name,
 * channel, language) is never touched, so admin edits survive every deploy.
 *
 * <p>Safe to run on several instances at once: the unique index turns a second
 * insert into a {@link DuplicateKeyException}, which is counted as "already present".
 * A failure is logged, never thrown — startup must not depend on seeding.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class NotificationTemplateSeeder implements ApplicationRunner {

    private static final String SEED_ROOT = "notification-seed/";
    private static final String SEEDED_BY = "seed";

    private final NotificationTemplateRepository repository;
    private final TemplateStore templateStore;
    private final ObjectMapper objectMapper;

    @Value("${notification.templates.seed.enabled:true}")
    private boolean enabled = true;

    @Value("${notification.templates.seed.tenants:khetisetu}")
    private List<String> tenants = List.of("khetisetu");

    /** templates.json */
    record SeedManifest(String tenantId, List<String> languages, List<SeedTemplate> templates) {
    }

    /** One entry of templates.json. Channel is empty for layouts. */
    record SeedTemplate(String kind, String name, String channel, String description,
                        List<String> placeholders, boolean defaultLayout) {
    }

    /** How many templates were inserted and how many were already in Mongo. */
    record SeedResult(int inserted, int alreadyPresent, int missingFiles) {
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            log.info("Notification template seeding is off (notification.templates.seed.enabled=false)");
            return;
        }
        for (String tenant : tenants) {
            try {
                SeedResult result = seedTenant(tenant.trim());
                log.info("Notification templates for {}: {} inserted, {} already present, {} seed files missing",
                        tenant, result.inserted(), result.alreadyPresent(), result.missingFiles());
            } catch (Exception e) {
                log.error("Could not seed notification templates for {}: {}", tenant, e.getMessage(), e);
            }
        }
        templateStore.clearCache();
    }

    SeedResult seedTenant(String tenantId) throws IOException {
        SeedManifest manifest = readJson(SEED_ROOT + tenantId + "/templates.json", new TypeReference<SeedManifest>() {
        }).orElseThrow(() -> new IOException("No " + SEED_ROOT + tenantId + "/templates.json on the classpath"));

        int inserted = 0;
        int alreadyPresent = 0;
        int missingFiles = 0;

        for (String language : manifest.languages()) {
            Map<String, String> subjects = readJson(subjectsPath(tenantId, language),
                    new TypeReference<Map<String, String>>() {
                    }).orElse(Map.of());

            for (SeedTemplate seed : manifest.templates()) {
                String bodyPath = bodyPath(tenantId, language, seed);
                Optional<String> body = readText(bodyPath);
                if (body.isEmpty()) {
                    log.warn("Seed file missing: {}", bodyPath);
                    missingFiles++;
                    continue;
                }

                if (alreadyInMongo(tenantId, language, seed)) {
                    alreadyPresent++;
                    continue;
                }

                try {
                    repository.insert(toDocument(tenantId, language, seed, subjects.get(seed.name()), body.get()));
                    inserted++;
                } catch (DuplicateKeyException e) {
                    alreadyPresent++; // another instance inserted it a moment ago
                }
            }
        }
        return new SeedResult(inserted, alreadyPresent, missingFiles);
    }

    private boolean alreadyInMongo(String tenantId, String language, SeedTemplate seed) {
        return repository.existsByTenantIdAndKindAndNameAndChannelAndLanguage(
                tenantId, seed.kind(), seed.name(), seed.channel(), language);
    }

    private static NotificationTemplateDoc toDocument(String tenantId, String language, SeedTemplate seed,
                                                      String subject, String body) {
        Instant now = Instant.now();
        NotificationTemplateDoc doc = new NotificationTemplateDoc();
        doc.setTenantId(tenantId);
        doc.setKind(seed.kind());
        doc.setName(seed.name());
        doc.setChannel(seed.channel());
        doc.setLanguage(language);
        doc.setSubject(subject);
        doc.setBody(body);
        doc.setPlaceholders(seed.placeholders() != null ? seed.placeholders() : List.of());
        doc.setDescription(seed.description());
        doc.setEnabled(true);
        doc.setDefaultLayout(seed.defaultLayout());
        doc.setVersion(1);
        doc.setCreatedAt(now);
        doc.setUpdatedAt(now);
        doc.setUpdatedBy(SEEDED_BY);
        return doc;
    }

    // ---------------------------------------------------------------- file paths

    static String subjectsPath(String tenantId, String language) {
        return SEED_ROOT + tenantId + "/" + language + "/subjects.json";
    }

    /** layouts/<name>.html, email/<name>.html, sms/<name>.txt or push/<name>.txt */
    static String bodyPath(String tenantId, String language, SeedTemplate seed) {
        String folder;
        if (KIND_LAYOUT.equals(seed.kind())) {
            folder = "layouts";
        } else if (CHANNEL_EMAIL.equals(seed.channel())) {
            folder = "email";
        } else if (CHANNEL_SMS.equals(seed.channel())) {
            folder = "sms";
        } else {
            folder = "push";
        }
        String extension = folder.equals("layouts") || folder.equals("email") ? ".html" : ".txt";
        return SEED_ROOT + tenantId + "/" + language + "/" + folder + "/" + seed.name() + extension;
    }

    // ---------------------------------------------------------------- reading files

    private <T> Optional<T> readJson(String path, TypeReference<T> type) throws IOException {
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            return Optional.empty();
        }
        try (InputStream in = resource.getInputStream()) {
            return Optional.of(objectMapper.readValue(in, type));
        }
    }

    /** File text with Windows line endings normalised and surrounding blank lines removed. */
    private static Optional<String> readText(String path) throws IOException {
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            return Optional.empty();
        }
        try (InputStream in = resource.getInputStream()) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n")
                    .strip();
            return text.isEmpty() ? Optional.empty() : Optional.of(text);
        }
    }
}
