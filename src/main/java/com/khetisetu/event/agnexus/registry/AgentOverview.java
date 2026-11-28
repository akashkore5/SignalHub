package com.khetisetu.event.agnexus.registry;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Registry metadata + live stats for one agent, combined — what the admin dashboard's
 * agent table actually renders. Never persisted; built on read in AgentRegistryService.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOverview {
    private String name;
    private String displayName;
    private String description;
    private String category;
    private boolean enabled;
    private boolean builtIn;
    private String preferredProvider;
    private String preferredModel;
    private String systemPromptOverride;
    private String nextAgent;
    private Double alertErrorRateThreshold;
    private Long alertLatencyMsThreshold;

    private long totalCalls;
    private long totalErrors;
    private double errorRate;
    private double averageDurationMs;
    private Instant lastUsedAt;
    private Instant lastErrorAt;
    private String lastErrorMessage;

    /** True if this is a node the graph engine actually has registered right now. */
    private boolean live;
}
