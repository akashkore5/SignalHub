package com.khetisetu.event.agnexus.agents;

import com.khetisetu.event.agnexus.engine.AgentContext;
import com.khetisetu.event.agnexus.engine.AgentNode;
import com.khetisetu.event.agnexus.engine.AgentResponse;
import com.khetisetu.event.agnexus.llm.LLMMessage;
import com.khetisetu.event.agnexus.llm.LLMProviderRouter;
import com.khetisetu.event.agnexus.llm.LLMResponse;
import com.khetisetu.event.agnexus.registry.AgentRegistryEntry;
import com.khetisetu.event.agnexus.registry.AgentRegistryService;
import com.khetisetu.event.agnexus.utils.PromptLoader;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

/**
 * Routes incoming queries to the appropriate specialized agent.
 * Uses the LLM to analyze the user's query, conversation context,
 * and decide which agent should handle it.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RouterAgent implements AgentNode {

    private final LLMProviderRouter llmRouter;
    private final PromptLoader promptLoader;
    private final AgentRegistryService registryService;

    @Override
    public String getName() {
        return "RouterAgent";
    }

    @Override
    public AgentResponse execute(AgentContext context) {
        long startTime = System.currentTimeMillis();

        // Candidate agents are built fresh from the registry every call — any enabled built-in
        // agent and any enabled custom (admin-created, no-code) agent is a routing target. A
        // disabled agent, or one the admin just created, takes effect on the very next message.
        // "System" agents (LogAnalysisAgent, NotificationAgent) are internal/ops tools, never
        // farmer-facing, so they're excluded from chat routing entirely.
        List<AgentRegistryEntry> candidates = registryService.enabledRoutableAgents().stream()
                .filter(e -> !"System".equals(e.getCategory()))
                .toList();

        String prompt = promptLoader.loadPrompt("router_prompt")
                .replace("{{userQuery}}", context.getUserQuery())
                .replace("{{crop}}", context.getCrop() != null ? context.getCrop() : "Not specified")
                .replace("{{location}}", context.getLocation() != null ? context.getLocation() : "Not specified")
                + buildCustomAgentsSection(candidates);

        // Build messages with conversation history for context-aware routing
        List<LLMMessage> messages = new ArrayList<>();
        messages.add(LLMMessage.system(prompt));

        // Add recent conversation context for better routing
        if (context.getConversationHistory() != null && !context.getConversationHistory().isEmpty()) {
            int historySize = Math.min(context.getConversationHistory().size(), 4);
            messages.addAll(context.getConversationHistory().subList(
                    context.getConversationHistory().size() - historySize,
                    context.getConversationHistory().size()));
        }

        messages.add(LLMMessage.user(context.getUserQuery()));

        LLMResponse response = llmRouter.chat(messages, context.getPreferredProvider());
        String decision = response.isSuccess() ? response.getContent().trim() : "GeneralChatAgent";

        // Clean up the decision — LLM might return extra text
        decision = cleanAgentDecision(decision, candidates);

        long duration = System.currentTimeMillis() - startTime;
        log.info("RouterAgent decision: '{}' for query: '{}' ({}ms, provider={})",
                decision, context.getUserQuery().substring(0, Math.min(50, context.getUserQuery().length())),
                duration, response.getProvider());

        return AgentResponse.builder()
                .response("Routing query to " + decision)
                .nextNode(decision)
                .terminal(false)
                .provider(response.getProvider())
                .tokensUsed(response.getPromptTokens() + response.getCompletionTokens())
                .executionTimeMs(duration)
                .build();
    }

    /** router_prompt.txt only hardcodes 4 agents (DiagnosisAgent/MarketAgent/AdvisoryAgent/
     *  GeneralChatAgent) from before the registry existed. Appends every OTHER enabled
     *  candidate — built-in ones the static prompt never mentioned (LogAnalysisAgent,
     *  NotificationAgent, ProactiveInsightAgent) and any admin-created custom agent — so they
     *  actually become reachable through normal chat instead of silently never being routed to.
     *  Built-in agents that got disabled are NOT removed from the static prompt text (low
     *  value, high prompt churn); cleanAgentDecision is what actually enforces "only route to
     *  a currently-enabled agent" by rejecting anything else. */
    private static final List<String> STATIC_PROMPT_AGENTS =
            List.of("DiagnosisAgent", "MarketAgent", "AdvisoryAgent", "GeneralChatAgent");

    private String buildCustomAgentsSection(List<AgentRegistryEntry> candidates) {
        List<AgentRegistryEntry> extra = candidates.stream()
                .filter(e -> !STATIC_PROMPT_AGENTS.contains(e.getId()))
                .toList();
        if (extra.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("\n\nAdditional agents available:\n");
        for (AgentRegistryEntry e : extra) {
            sb.append("- ").append(e.getId()).append(": ")
                    .append(e.getDescription() != null ? e.getDescription() : "(no description)")
                    .append("\n");
        }
        return sb.toString();
    }

    /**
     * Clean up the LLM's agent decision to extract just the agent name, and reject anything
     * that isn't currently an enabled candidate (an admin-disabled or deleted agent, or the LLM
     * hallucinating a name).
     */
    private String cleanAgentDecision(String raw, List<AgentRegistryEntry> candidates) {
        if (raw == null || raw.isBlank()) return "GeneralChatAgent";

        List<String> candidateNames = candidates.stream().map(AgentRegistryEntry::getId).toList();

        for (String agent : candidateNames) {
            if (raw.contains(agent)) {
                return agent;
            }
        }

        String trimmed = raw.replaceAll("[^a-zA-Z0-9]", "");
        for (String agent : candidateNames) {
            if (trimmed.equalsIgnoreCase(agent)) {
                return agent;
            }
        }

        log.warn("Unexpected or disabled routing decision '{}', defaulting to GeneralChatAgent", raw);
        return "GeneralChatAgent";
    }
}
