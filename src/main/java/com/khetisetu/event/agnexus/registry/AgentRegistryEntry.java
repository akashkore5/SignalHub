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
 * Admin-manageable metadata for one agent node. The id is always the agent's
 * {@link com.khetisetu.event.agnexus.engine.AgentNode#getName()} so this document is the
 * single source of truth for "does this agent exist and is it allowed to run" — the graph
 * engine checks {@code enabled} before invoking a node every single request.
 *
 * <p>One document per registered agent, auto-seeded on startup for any node the engine
 * discovers that doesn't have one yet (see AgentRegistryService#seedFromEngine).</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "agent_registry")
public class AgentRegistryEntry {

    @Id
    private String id; // == agent node name, e.g. "MarketAgent"

    private String displayName;

    private String description;

    /** Free-form grouping for the admin UI, e.g. "Routing", "Advisory", "System". */
    private String category;

    /**
     * When false, the graph engine refuses to invoke this node and routes to
     * GeneralChatAgent instead (or terminates gracefully if GeneralChatAgent itself is
     * disabled). RouterAgent cannot be disabled — chat has nowhere to start without it.
     */
    @Builder.Default
    private boolean enabled = true;

    /**
     * When set and the provider has available keys, LLMProviderRouter is called with this
     * provider explicitly (AgentGraphEngine reads this into AgentContext.preferredProvider
     * before every invocation) — falls back to normal failover if the preferred provider has
     * no keys or errors.
     */
    private String preferredProvider;
    private String preferredModel; // informational only — providers don't yet take a model param

    /**
     * For a built-in agent: extra instructions appended after its own hardcoded prompt (never
     * replaces it, so the agent's required template variables keep working). For a custom
     * (builtIn=false) agent: this IS its entire system prompt — required at creation time.
     */
    private String systemPromptOverride;

    /**
     * Simple linear workflow chaining: after this agent produces a non-terminal response, route
     * unconditionally to this agent next instead of back through RouterAgent. Null means normal
     * behavior (agent's own nextNode decision, or terminal). Intended for custom agents that
     * need a fixed two-step pipeline (e.g. "always hand off to AdvisoryAgent afterward").
     */
    private String nextAgent;

    /**
     * Alert thresholds, checked by AlertCheckService on a schedule against this agent's recent
     * activity window. Null disables that particular alert (0 would fire on the very first
     * error/slow call, which isn't useful). Sane defaults are set at seed time, not here, so an
     * explicit "turn this off" (null) is distinguishable from "not configured yet".
     */
    private Double alertErrorRateThreshold; // e.g. 0.3 = alert once recent error rate exceeds 30%
    private Long alertLatencyMsThreshold;   // e.g. 8000 = alert once recent avg latency exceeds 8s

    @Indexed
    @Builder.Default
    private boolean builtIn = true; // false for custom agents created via the admin UI

    @Builder.Default
    private Instant createdAt = Instant.now();

    @Builder.Default
    private Instant updatedAt = Instant.now();
}
