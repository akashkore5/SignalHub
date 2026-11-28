package com.khetisetu.event.agnexus.registry;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/**
 * Admin-defined ordered chain of agents — "workflows" referenced as a future use case when
 * {@link AgentRegistryEntry#getNextAgent()} was introduced. A workflow doesn't add any new
 * execution concept: it's a named, orderable view over the same {@code nextAgent} field the
 * graph engine already reads, so creating/editing/deleting one just writes through to the
 * {@code steps}' registry entries via {@link AgentWorkflowService}. {@code steps.get(0)} is the
 * entry point a conversation reaches this workflow through (normal router dispatch, same as any
 * other agent); each subsequent step is where the previous one unconditionally hands off next.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "agent_workflows")
public class AgentWorkflow {

    @Id
    private String id;

    @Indexed(unique = true)
    private String name;

    private String description;

    /** Ordered agent names. Must have at least one step; no agent may appear twice. */
    private List<String> steps;

    @Builder.Default
    private boolean enabled = true;

    @Builder.Default
    private Instant createdAt = Instant.now();

    @Builder.Default
    private Instant updatedAt = Instant.now();
}
