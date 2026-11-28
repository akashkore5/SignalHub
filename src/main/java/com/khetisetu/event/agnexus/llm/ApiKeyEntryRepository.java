package com.khetisetu.event.agnexus.llm;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface ApiKeyEntryRepository extends MongoRepository<ApiKeyEntry, String> {
    List<ApiKeyEntry> findByProviderAndEnabledTrue(String provider);

    List<ApiKeyEntry> findAllByOrderByProviderAscAddedAtAsc();
}
