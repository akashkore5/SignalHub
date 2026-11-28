package com.khetisetu.event.agnexus.registry;

import com.khetisetu.event.agnexus.engine.AgentNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * On startup, makes sure every agent node Spring discovered has a registry entry — so the
 * admin dashboard has something to show (and something to flip enabled/disabled) even before
 * anyone has touched the registry. Deliberately depends on the raw {@code List<AgentNode>}
 * bean list (same one AgentGraphEngine's constructor takes), not on AgentGraphEngine itself,
 * to avoid a circular dependency (the engine depends on AgentRegistryService).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AgentRegistrySeeder implements ApplicationRunner {

    private final List<AgentNode> agentNodes;
    private final AgentRegistryService registryService;

    private static final Map<String, String[]> KNOWN_AGENTS = Map.ofEntries(
            // {displayName, description, category}
            Map.entry("RouterAgent", new String[]{"Router",
                    "Routes incoming queries to the appropriate specialized agent using the LLM.", "Routing"}),
            Map.entry("DiagnosisAgent", new String[]{"Crop Diagnosis",
                    "Diagnoses crop diseases and pests from text or image descriptions.", "Advisory"}),
            Map.entry("MarketAgent", new String[]{"Market Prices",
                    "Mandi price insights and trading recommendations.", "Advisory"}),
            Map.entry("AdvisoryAgent", new String[]{"Farming Advisory",
                    "Weather-aware general farming advice.", "Advisory"}),
            Map.entry("LogAnalysisAgent", new String[]{"Log Analysis",
                    "Diagnoses application logs for system/ops insight (internal use).", "System"}),
            Map.entry("NotificationAgent", new String[]{"Notifications",
                    "Handles user requests to configure push notifications.", "System"}),
            Map.entry("GeneralChatAgent", new String[]{"General Chat",
                    "Fallback for casual queries and anything that doesn't fit a specialist agent.", "Routing"}),
            Map.entry("ProactiveInsightAgent", new String[]{"Proactive Insights",
                    "Generates unprompted, proactive advice for users.", "Advisory"}));

    @Override
    public void run(ApplicationArguments args) {
        for (AgentNode node : agentNodes) {
            String name = node.getName();
            String[] meta = KNOWN_AGENTS.get(name);
            registryService.ensureSeeded(name,
                    meta != null ? meta[0] : name,
                    meta != null ? meta[1] : "No description yet — edit this in the admin dashboard.",
                    meta != null ? meta[2] : "Uncategorized");
        }
        log.info("Agent registry seed check complete for {} node(s)", agentNodes.size());
    }
}
