package com.khetisetu.event.agnexus.registry;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Running counters for one agent, updated atomically on every invocation by
 * AgentRegistryService#recordInvocation. One document per agent (id == agent name) —
 * this is a live rollup, not a log; see {@link AgentInvocation} for the per-call history
 * the dashboard's recent-activity view reads from.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "agent_stats")
public class AgentStats {

    @Id
    private String id; // == agent node name

    @Builder.Default
    private long totalCalls = 0;

    @Builder.Default
    private long totalErrors = 0;

    @Builder.Default
    private long totalTokens = 0;

    /** Sum of execution times in ms, divided by totalCalls to get the running average. */
    @Builder.Default
    private long totalDurationMs = 0;

    private Instant lastUsedAt;

    private Instant lastErrorAt;

    private String lastErrorMessage;

    public double averageDurationMs() {
        return totalCalls == 0 ? 0 : (double) totalDurationMs / totalCalls;
    }

    public double errorRate() {
        return totalCalls == 0 ? 0 : (double) totalErrors / totalCalls;
    }
}
