package com.khetisetu.event.agnexus.registry;

import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface AgentInvocationRepository extends MongoRepository<AgentInvocation, String> {

    List<AgentInvocation> findByAgentNameOrderByTimestampDesc(String agentName, Pageable pageable);

    List<AgentInvocation> findAllByOrderByTimestampDesc(Pageable pageable);

    List<AgentInvocation> findByAgentNameAndSuccessFalseOrderByTimestampDesc(String agentName, Pageable pageable);
}
