package com.khetisetu.event.agnexus.engine;

import com.khetisetu.event.agnexus.llm.LLMMessage;
import com.khetisetu.event.agnexus.rag.KnowledgeDocument;
import lombok.Builder;
import lombok.Data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Context object passed through the agent graph during execution.
 * Contains user input, conversation history, RAG documents, execution state,
 * and accumulated results from agent/tool execution.
 */
@Data
@Builder
public class AgentContext {

    // === User Input ===
    private String userQuery;
    private String farmerId;
    private String location;
    private String crop;
    private String sessionId;
    private String language;

    // === Conversation Memory ===
    private String conversationId;
    @Builder.Default
    private List<LLMMessage> conversationHistory = new ArrayList<>();

    // === RAG Context ===
    @Builder.Default
    private List<KnowledgeDocument> ragDocuments = new ArrayList<>();
    private String augmentedContext;

    /**
     * Set by AgentGraphEngine from the agent registry right before invoking the current node —
     * non-null only when an admin has set a preferredProvider for this specific agent. Agents
     * that call the LLM pass this through to LLMProviderRouter.chat(messages, preferredProvider)
     * so the admin-configured preference actually takes effect, instead of only being a label.
     */
    private String preferredProvider;

    /**
     * Set by AgentGraphEngine from the agent registry right before invoking the current node —
     * for a custom (non-built-in) agent, this is its entire system prompt; for a built-in agent
     * with an override set, these are ADDITIONAL instructions appended after its own hardcoded
     * prompt (never a replacement — built-in agents keep their template variables working).
     */
    private String systemPromptOverride;

    // === Execution State ===
    @Builder.Default
    private GraphState currentState = GraphState.ROUTING;
    @Builder.Default
    private List<ExecutionStep> executionTrace = new ArrayList<>();
    @Builder.Default
    private int iterationCount = 0;

    // === Agent Memory & Results ===
    @Builder.Default
    private Map<String, Object> agentMemory = new HashMap<>();
    @Builder.Default
    private Map<String, Object> metadata = new HashMap<>();
    @Builder.Default
    private Map<String, Object> toolResults = new HashMap<>();

    /**
     * Add a step to the execution trace for debugging/admin visibility.
     */
    public void addTraceStep(String agentName, String action, String detail, long durationMs) {
        executionTrace.add(new ExecutionStep(agentName, action, detail, durationMs));
    }

    /**
     * Represents one step in the execution trace.
     */
    public record ExecutionStep(String agentName, String action, String detail, long durationMs) {}
}
