package com.khetisetu.event.agnexus.engine;

import com.khetisetu.event.agnexus.llm.LLMMessage;
import com.khetisetu.event.agnexus.llm.LLMProviderRouter;
import com.khetisetu.event.agnexus.llm.LLMResponse;
import com.khetisetu.event.agnexus.registry.AgentRegistryEntry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Generic executor for admin-created custom agents (AgentRegistryEntry.builtIn == false) — the
 * "no-code agent creation" counterpart to the hardcoded agent classes in the agents/ package.
 * Not itself an {@link AgentNode} (it has no single fixed name); AgentGraphEngine calls it
 * directly whenever the current node name isn't a registered Spring bean but IS a custom
 * registry entry.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CustomAgentNode {

    private final LLMProviderRouter llmRouter;

    public AgentResponse execute(AgentContext context, AgentRegistryEntry entry) {
        List<LLMMessage> messages = new ArrayList<>();

        String systemPrompt = entry.getSystemPromptOverride();
        if (context.getAugmentedContext() != null && !context.getAugmentedContext().isBlank()) {
            systemPrompt = systemPrompt + "\n\nRelevant knowledge base context:\n" + context.getAugmentedContext();
        }
        messages.add(LLMMessage.system(systemPrompt));

        if (context.getConversationHistory() != null && !context.getConversationHistory().isEmpty()) {
            int historySize = Math.min(context.getConversationHistory().size(), 6);
            messages.addAll(context.getConversationHistory().subList(
                    context.getConversationHistory().size() - historySize,
                    context.getConversationHistory().size()));
        }
        messages.add(LLMMessage.user(context.getUserQuery()));

        LLMResponse response = llmRouter.chat(messages, entry.getPreferredProvider());

        String nextAgent = entry.getNextAgent();
        boolean terminal = nextAgent == null || nextAgent.isBlank() || nextAgent.equals(entry.getId());

        return AgentResponse.builder()
                .response(response.isSuccess() ? response.getContent()
                        : "I'm sorry, I couldn't process that right now.")
                .nextNode(terminal ? null : nextAgent)
                .terminal(terminal)
                .provider(response.getProvider())
                .tokensUsed(response.getPromptTokens() + response.getCompletionTokens())
                .build();
    }
}
