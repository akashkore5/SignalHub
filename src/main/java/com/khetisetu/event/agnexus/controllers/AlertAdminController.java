package com.khetisetu.event.agnexus.controllers;

import com.khetisetu.event.agnexus.alerts.AgentAlert;
import com.khetisetu.event.agnexus.alerts.AgentAlertRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/**
 * Admin read/acknowledge API for agent alerts (raised by AlertCheckService). Protected by
 * ApiKeyAuthFilter the same way as the rest of /api/agent/admin/**.
 */
@RestController
@RequestMapping("/api/agent/admin/alerts")
@RequiredArgsConstructor
public class AlertAdminController {

    private final AgentAlertRepository alertRepository;

    @GetMapping
    public ResponseEntity<List<AgentAlert>> listAlerts(
            @RequestParam(defaultValue = "false") boolean unresolvedOnly,
            @RequestParam(defaultValue = "50") int limit) {
        List<AgentAlert> alerts = unresolvedOnly
                ? alertRepository.findByResolvedAtIsNullOrderByTriggeredAtDesc()
                : alertRepository.findAllByOrderByTriggeredAtDesc(PageRequest.of(0, Math.min(limit, 200)));
        return ResponseEntity.ok(alerts);
    }

    @PutMapping("/{id}/acknowledge")
    public ResponseEntity<AgentAlert> acknowledge(@PathVariable String id) {
        return alertRepository.findById(id)
                .map(alert -> {
                    alert.setAcknowledged(true);
                    return ResponseEntity.ok(alertRepository.save(alert));
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
