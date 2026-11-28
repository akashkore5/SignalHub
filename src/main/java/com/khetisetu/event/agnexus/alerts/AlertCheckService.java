package com.khetisetu.event.agnexus.alerts;

import com.khetisetu.event.agnexus.registry.AgentInvocation;
import com.khetisetu.event.agnexus.registry.AgentInvocationRepository;
import com.khetisetu.event.agnexus.registry.AgentRegistryEntry;
import com.khetisetu.event.agnexus.registry.AgentRegistryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Checks every agent's recent activity window against its configured alert thresholds
 * (AgentRegistryEntry.alertErrorRateThreshold / alertLatencyMsThreshold) and raises or
 * auto-resolves an {@link AgentAlert} accordingly. In-app only — the admin dashboard polls
 * /api/agent/admin/alerts; there's no email/push/Slack channel wired up yet.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AlertCheckService {

    /** How many of an agent's most recent calls to evaluate per check — a window, not all-time,
     *  so a bad patch 3 hours ago doesn't keep an alert open forever once things recover. */
    private static final int WINDOW_SIZE = 20;
    private static final int MIN_CALLS_TO_EVALUATE = 5; // don't alert on 1 unlucky call out of 1

    private final AgentRegistryRepository registryRepository;
    private final AgentInvocationRepository invocationRepository;
    private final AgentAlertRepository alertRepository;

    @Scheduled(fixedDelayString = "${agent.alerts.check-interval-ms:300000}") // every 5 minutes
    public void checkAll() {
        List<AgentRegistryEntry> agents = registryRepository.findAll();
        for (AgentRegistryEntry agent : agents) {
            try {
                checkAgent(agent);
            } catch (Exception e) {
                log.warn("Alert check failed for {}: {}", agent.getId(), e.getMessage());
            }
        }
    }

    private void checkAgent(AgentRegistryEntry agent) {
        List<AgentInvocation> recent = invocationRepository.findByAgentNameOrderByTimestampDesc(
                agent.getId(), PageRequest.of(0, WINDOW_SIZE));
        if (recent.size() < MIN_CALLS_TO_EVALUATE) {
            return;
        }

        double errorRate = recent.stream().filter(i -> !i.isSuccess()).count() / (double) recent.size();
        double avgLatency = recent.stream().mapToLong(AgentInvocation::getDurationMs).average().orElse(0);

        evaluateThreshold(agent, AgentAlert.AlertType.ERROR_RATE, agent.getAlertErrorRateThreshold(),
                errorRate, v -> String.format("Error rate %.0f%% over the last %d calls", v * 100, recent.size()));

        evaluateThreshold(agent, AgentAlert.AlertType.LATENCY,
                agent.getAlertLatencyMsThreshold() != null ? agent.getAlertLatencyMsThreshold().doubleValue() : null,
                avgLatency, v -> String.format("Average latency %.0fms over the last %d calls", v, recent.size()));
    }

    private void evaluateThreshold(AgentRegistryEntry agent, AgentAlert.AlertType type, Double threshold,
            double observed, java.util.function.Function<Double, String> messageBuilder) {
        var existing = alertRepository.findFirstByAgentNameAndTypeAndResolvedAtIsNull(agent.getId(), type);

        if (threshold == null) {
            // Alerting disabled for this metric — auto-resolve any alert left open from before
            // it was disabled, so it doesn't sit open forever.
            existing.ifPresent(a -> resolve(a, observed));
            return;
        }

        boolean breaching = observed > threshold;

        if (breaching && existing.isEmpty()) {
            AgentAlert alert = AgentAlert.builder()
                    .id(UUID.randomUUID().toString())
                    .agentName(agent.getId())
                    .type(type)
                    .message(messageBuilder.apply(observed))
                    .observedValue(observed)
                    .threshold(threshold)
                    .triggeredAt(Instant.now())
                    .build();
            alertRepository.save(alert);
            log.warn("ALERT [{}] {}: {}", agent.getId(), type, alert.getMessage());
        } else if (!breaching) {
            existing.ifPresent(a -> resolve(a, observed));
        }
        // breaching && existing.isPresent(): already alerted, leave it open — don't spam new rows.
    }

    private void resolve(AgentAlert alert, double observedAtResolution) {
        alert.setResolvedAt(Instant.now());
        alertRepository.save(alert);
        log.info("Alert resolved [{}] {} (now {})", alert.getAgentName(), alert.getType(), observedAtResolution);
    }
}
