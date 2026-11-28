package com.khetisetu.event.agnexus.registry;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface AgentWorkflowRepository extends MongoRepository<AgentWorkflow, String> {
    Optional<AgentWorkflow> findByName(String name);
    boolean existsByName(String name);
}
