package com.khetisetu.event.notifications.config;

import com.khetisetu.event.notifications.model.NotificationTemplateDoc;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * One template per (tenant, kind, name, channel, language) — e.g. only one Hindi
 * "equipment_booking_created_owner" email for khetisetu.
 *
 * <p>createIndex is a no-op when the index already exists. A failure is logged,
 * not thrown: sending must not depend on index creation.
 */
@Configuration
@RequiredArgsConstructor
@Slf4j
public class NotificationTemplateIndexInitializer {

    private final MongoTemplate mongoTemplate;

    @Bean
    public ApplicationRunner createNotificationTemplateIndexes() {
        return args -> {
            try {
                mongoTemplate.getCollection(NotificationTemplateDoc.COLLECTION).createIndex(
                        Indexes.ascending("tenantId", "kind", "name", "channel", "language"),
                        new IndexOptions().unique(true).name("tenant_kind_name_channel_language_unique"));
                log.info("Index ready on {}", NotificationTemplateDoc.COLLECTION);
            } catch (Exception e) {
                log.error("Could not create index on {}: {}", NotificationTemplateDoc.COLLECTION, e.getMessage());
            }
        };
    }
}
