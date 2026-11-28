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

    /** Informational only today — not yet wired to the LLM provider router per-agent. */
    private String preferredProvider;
    private String preferredModel;

    @Indexed
    @Builder.Default
    private boolean builtIn = true; // false for custom agents created via the admin UI (future use)

    @Builder.Default
    private Instant createdAt = Instant.now();

    @Builder.Default
    private Instant updatedAt = Instant.now();
}
