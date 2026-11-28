package com.khetisetu.event.agnexus.registry;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Single source of truth for "which agents exist, are they allowed to run, and how are they
 * doing" — backs the admin AI-agents dashboard. Deliberately has NO dependency on
 * AgentGraphEngine (that would create a constructor cycle); the engine depends on this
 * service instead, calling {@link #isEnabled} before every node execution and
 * {@link #recordInvocation} after every one.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgentRegistryService {

    private final AgentRegistryRepository registryRepository;
    private final AgentStatsRepository statsRepository;
    private final AgentInvocationRepository invocationRepository;
    private final MongoTemplate mongoTemplate;

    /**
     * Agents that must never be disabled — the graph has no sane entry point or fallback
     * without them.
     */
    private static final java.util.Set<String> PROTECTED_AGENTS = java.util.Set.of("RouterAgent", "GeneralChatAgent");

    /**
     * Creates a registry entry for any agent name that doesn't have one yet. Safe to call
     * repeatedly (e.g. on every app startup) — existing entries are left untouched.
     */
    public void ensureSeeded(String name, String displayName, String description, String category) {
        if (registryRepository.existsById(name)) {
            return;
        }
        registryRepository.save(AgentRegistryEntry.builder()
                .id(name)
                .displayName(displayName)
                .description(description)
                .category(category)
                .enabled(true)
                .builtIn(true)
                .alertErrorRateThreshold(0.3)
                .alertLatencyMsThreshold(10_000L)
                .build());
        log.info("Seeded agent registry entry for {}", name);
    }

    public boolean isEnabled(String agentName) {
        if (PROTECTED_AGENTS.contains(agentName)) {
            return true;
        }
        return registryRepository.findById(agentName)
                .map(AgentRegistryEntry::isEnabled)
                .orElse(true); // unknown agent (not yet seeded) — fail open rather than break chat
    }

    /** Atomic upsert — safe under concurrent requests for the same agent. */
    public void recordInvocation(String agentName, boolean success, long durationMs, int tokensUsed,
            String provider, String conversationId, String errorMessage) {
        try {
            Update update = new Update()
                    .inc("totalCalls", 1)
                    .inc("totalTokens", tokensUsed)
                    .inc("totalDurationMs", durationMs)
                    .set("lastUsedAt", Instant.now());
            if (!success) {
                update.inc("totalErrors", 1)
                        .set("lastErrorAt", Instant.now())
                        .set("lastErrorMessage", truncate(errorMessage, 500));
            }
            mongoTemplate.findAndModify(
                    Query.query(where("_id").is(agentName)),
                    update,
                    FindAndModifyOptions.options().upsert(true).returnNew(false),
                    AgentStats.class);

            invocationRepository.save(AgentInvocation.builder()
                    .id(UUID.randomUUID().toString())
                    .agentName(agentName)
                    .success(success)
                    .durationMs(durationMs)
                    .tokensUsed(tokensUsed)
                    .provider(provider)
                    .conversationId(conversationId)
                    .errorMessage(truncate(errorMessage, 500))
                    .build());
        } catch (Exception e) {
            // Stats are best-effort — never let a logging failure break the actual chat.
            log.warn("Failed to record invocation for {}: {}", agentName, e.getMessage());
        }
    }

    public List<AgentOverview> listAgents(java.util.Set<String> liveAgentNames) {
        Map<String, AgentStats> statsById = statsRepository.findAll().stream()
                .collect(Collectors.toMap(AgentStats::getId, s -> s));

        return registryRepository.findAll().stream()
                .map(entry -> toOverview(entry, statsById.get(entry.getId()), liveAgentNames.contains(entry.getId())))
                .sorted((a, b) -> a.getName().compareTo(b.getName()))
                .collect(Collectors.toList());
    }

    public Optional<AgentOverview> getAgent(String name, java.util.Set<String> liveAgentNames) {
        return registryRepository.findById(name)
                .map(entry -> toOverview(entry, statsRepository.findById(name).orElse(null),
                        liveAgentNames.contains(name)));
    }

    public AgentRegistryEntry updateAgent(String name, UpdateAgentRequest request) {
        AgentRegistryEntry entry = registryRepository.findById(name)
                .orElseThrow(() -> new IllegalArgumentException("Unknown agent: " + name));
        if (request.enabled() != null) {
            if (!request.enabled() && PROTECTED_AGENTS.contains(name)) {
                throw new IllegalArgumentException(name + " cannot be disabled — it's required for the chat graph to function");
            }
            entry.setEnabled(request.enabled());
        }
        if (request.displayName() != null) entry.setDisplayName(request.displayName());
        if (request.description() != null) entry.setDescription(request.description());
        if (request.category() != null) entry.setCategory(request.category());
        if (request.preferredProvider() != null) entry.setPreferredProvider(request.preferredProvider());
        if (request.preferredModel() != null) entry.setPreferredModel(request.preferredModel());
        if (request.systemPromptOverride() != null) entry.setSystemPromptOverride(request.systemPromptOverride());
        if (request.nextAgent() != null) entry.setNextAgent(request.nextAgent().isBlank() ? null : request.nextAgent());
        if (request.alertErrorRateThreshold() != null) entry.setAlertErrorRateThreshold(request.alertErrorRateThreshold());
        if (request.alertLatencyMsThreshold() != null) entry.setAlertLatencyMsThreshold(request.alertLatencyMsThreshold());
        entry.setUpdatedAt(Instant.now());
        return registryRepository.save(entry);
    }

    /**
     * Creates a brand-new custom agent — no Java code, no deploy. It becomes immediately
     * reachable: RouterAgent's candidate list is built dynamically from enabled registry
     * entries (see RouterAgent#buildAvailableAgentsSection), so as soon as this is enabled the
     * router can start routing matching queries to it. Executed generically by
     * CustomAgentNode using its systemPromptOverride as the full prompt.
     */
    public AgentRegistryEntry createCustomAgent(CreateAgentRequest request) {
        String name = request.name();
        if (name == null || !name.matches("[A-Za-z][A-Za-z0-9]{2,40}")) {
            throw new IllegalArgumentException(
                    "Agent name must be 3-41 alphanumeric characters, starting with a letter");
        }
        if (registryRepository.existsById(name)) {
            throw new IllegalArgumentException("An agent named '" + name + "' already exists");
        }
        if (request.systemPrompt() == null || request.systemPrompt().isBlank()) {
            throw new IllegalArgumentException("systemPrompt is required for a custom agent");
        }
        AgentRegistryEntry entry = AgentRegistryEntry.builder()
                .id(name)
                .displayName(request.displayName() != null ? request.displayName() : name)
                .description(request.description())
                .category(request.category() != null ? request.category() : "Custom")
                .enabled(true)
                .builtIn(false)
                .preferredProvider(request.preferredProvider())
                .preferredModel(request.preferredModel())
                .systemPromptOverride(request.systemPrompt())
                .nextAgent(request.nextAgent())
                .alertErrorRateThreshold(0.3)
                .alertLatencyMsThreshold(10_000L)
                .build();
        AgentRegistryEntry saved = registryRepository.save(entry);
        log.info("Custom agent '{}' created", name);
        return saved;
    }

    /** Only custom (builtIn=false) agents can be deleted — built-in ones are Java code. */
    public void deleteCustomAgent(String name) {
        AgentRegistryEntry entry = registryRepository.findById(name)
                .orElseThrow(() -> new IllegalArgumentException("Unknown agent: " + name));
        if (entry.isBuiltIn()) {
            throw new IllegalArgumentException(name + " is a built-in agent and can't be deleted, only disabled");
        }
        registryRepository.deleteById(name);
        statsRepository.deleteById(name);
    }

    /** All enabled agents the router may pick from, for building its dynamic candidate list. */
    public List<AgentRegistryEntry> enabledRoutableAgents() {
        return registryRepository.findAll().stream()
                .filter(AgentRegistryEntry::isEnabled)
                .filter(e -> !"RouterAgent".equals(e.getId()))
                .collect(Collectors.toList());
    }

    public Optional<AgentRegistryEntry> findEntry(String name) {
        return registryRepository.findById(name);
    }

    public List<AgentInvocation> recentActivity(String agentName, int limit) {
        PageRequest page = PageRequest.of(0, Math.min(limit, 200), Sort.by(Sort.Direction.DESC, "timestamp"));
        return agentName == null || agentName.isBlank()
                ? invocationRepository.findAllByOrderByTimestampDesc(page)
                : invocationRepository.findByAgentNameOrderByTimestampDesc(agentName, page);
    }

    private AgentOverview toOverview(AgentRegistryEntry entry, AgentStats stats, boolean live) {
        return AgentOverview.builder()
                .name(entry.getId())
                .displayName(entry.getDisplayName())
                .description(entry.getDescription())
                .category(entry.getCategory())
                .enabled(entry.isEnabled())
                .builtIn(entry.isBuiltIn())
                .preferredProvider(entry.getPreferredProvider())
                .preferredModel(entry.getPreferredModel())
                .systemPromptOverride(entry.getSystemPromptOverride())
                .nextAgent(entry.getNextAgent())
                .alertErrorRateThreshold(entry.getAlertErrorRateThreshold())
                .alertLatencyMsThreshold(entry.getAlertLatencyMsThreshold())
                .totalCalls(stats != null ? stats.getTotalCalls() : 0)
                .totalErrors(stats != null ? stats.getTotalErrors() : 0)
                .errorRate(stats != null ? stats.errorRate() : 0)
                .averageDurationMs(stats != null ? stats.averageDurationMs() : 0)
                .lastUsedAt(stats != null ? stats.getLastUsedAt() : null)
                .lastErrorAt(stats != null ? stats.getLastErrorAt() : null)
                .lastErrorMessage(stats != null ? stats.getLastErrorMessage() : null)
                .live(live)
                .build();
    }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
