package com.khetisetu.event.agnexus.registry;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface AgentRegistryRepository extends MongoRepository<AgentRegistryEntry, String> {
}
