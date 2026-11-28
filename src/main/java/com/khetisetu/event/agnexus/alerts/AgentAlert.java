package com.khetisetu.event.agnexus.alerts;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * An alert raised by AlertCheckService when an agent's recent error rate or average latency
 * crosses its configured threshold. In-app only today (surfaced on the admin dashboard) — no
 * email/push/Slack channel wired up yet.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "agent_alerts")
public class AgentAlert {

    @Id
    private String id;

    @Indexed
    private String agentName;

    private AlertType type;

    private String message;

    /** The metric value that triggered this alert, e.g. 0.42 for a 42% error rate. */
    private double observedValue;

    private double threshold;

    @Builder.Default
    private Instant triggeredAt = Instant.now();

    /** Null while the condition is still breaching; set once it recovers below threshold. */
    private Instant resolvedAt;

    @Builder.Default
    private boolean acknowledged = false;

    public enum AlertType {
        ERROR_RATE, LATENCY
    }
}
