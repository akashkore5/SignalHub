package com.khetisetu.event.notifications.repository;

import com.khetisetu.event.notifications.model.NotificationTemplateDoc;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.List;

/**
 * Read access to admin-edited templates. Writes happen in the KhetiSetu admin API.
 *
 * <p>Both queries return lists so a stray duplicate can never throw;
 * the unique index normally keeps the content lookup to one result.
 */
public interface NotificationTemplateRepository extends MongoRepository<NotificationTemplateDoc, String> {

    @Query("{ 'tenantId': ?0, 'kind': 'CONTENT', 'name': ?1, 'channel': ?2, 'language': ?3, 'enabled': true }")
    List<NotificationTemplateDoc> findEnabledContent(String tenantId, String name, String channel, String language);

    @Query("{ 'tenantId': ?0, 'kind': 'LAYOUT', 'enabled': true }")
    List<NotificationTemplateDoc> findEnabledLayouts(String tenantId);

    /** Used by the seeder. A null channel (layouts) matches documents without a channel. */
    boolean existsByTenantIdAndKindAndNameAndChannelAndLanguage(String tenantId, String kind, String name,
                                                                String channel, String language);
}
