package com.khetisetu.event.agnexus.alerts;

import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface AgentAlertRepository extends MongoRepository<AgentAlert, String> {

    Optional<AgentAlert> findFirstByAgentNameAndTypeAndResolvedAtIsNull(String agentName, AgentAlert.AlertType type);

    List<AgentAlert> findByResolvedAtIsNullOrderByTriggeredAtDesc();

    List<AgentAlert> findAllByOrderByTriggeredAtDesc(Pageable pageable);
}
