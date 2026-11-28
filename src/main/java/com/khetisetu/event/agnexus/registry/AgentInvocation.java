package com.khetisetu.event.agnexus.registry;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * One row per agent-node execution — the raw feed behind the admin dashboard's recent-activity
 * view and (future) alerting. TTL-indexed to auto-expire after 7 days; {@link AgentStats} is
 * the cheap-to-read lifetime rollup, this is for "what actually happened in the last hour."
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "agent_invocations")
public class AgentInvocation {

    @Id
    private String id;

    @Indexed
    private String agentName;

    @Indexed(expireAfterSeconds = 7 * 24 * 60 * 60)
    @Builder.Default
    private Instant timestamp = Instant.now();

    private boolean success;

    private long durationMs;

    private int tokensUsed;

    private String provider;

    private String conversationId;

    /** Truncated — this is for spotting a failure pattern, not full error reporting. */
    private String errorMessage;
}
