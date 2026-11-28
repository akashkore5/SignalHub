package com.khetisetu.event.agnexus.controllers;

import com.khetisetu.event.agnexus.engine.AgentGraphEngine;
import com.khetisetu.event.agnexus.registry.AgentInvocation;
import com.khetisetu.event.agnexus.registry.AgentOverview;
import com.khetisetu.event.agnexus.registry.AgentRegistryEntry;
import com.khetisetu.event.agnexus.registry.AgentRegistryService;
import com.khetisetu.event.agnexus.registry.CreateAgentRequest;
import com.khetisetu.event.agnexus.registry.UpdateAgentRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Admin management API for the agent registry — status, enable/disable, config, and recent
 * activity. Protected by ApiKeyAuthFilter (X-API-Key header) since this service has no
 * JWT/session auth of its own; the khetisetu admin dashboard calls this with the shared key.
 */
@RestController
@RequestMapping("/api/agent/admin")
@RequiredArgsConstructor
public class AgentAdminController {

    private final AgentRegistryService registryService;
    private final AgentGraphEngine engine;

    /** Every agent the registry knows about, combined with its live stats. */
    @GetMapping("/agents")
    public ResponseEntity<List<AgentOverview>> listAgents() {
        return ResponseEntity.ok(registryService.listAgents(engine.getRegisteredAgents()));
    }

    @GetMapping("/agents/{name}")
    public ResponseEntity<AgentOverview> getAgent(@PathVariable String name) {
        return registryService.getAgent(name, engine.getRegisteredAgents())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /** Toggle enabled, edit description/category/preferred provider+model. */
    @PutMapping("/agents/{name}")
    public ResponseEntity<?> updateAgent(@PathVariable String name, @RequestBody UpdateAgentRequest request) {
        try {
            registryService.updateAgent(name, request);
            return registryService.getAgent(name, engine.getRegisteredAgents())
                    .map(ResponseEntity::ok)
                    .orElseGet(() -> ResponseEntity.notFound().build());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(java.util.Map.of("error", e.getMessage()));
        }
    }

    /** Recent invocations across all agents, or just one agent via ?agent=. */
    @GetMapping("/activity")
    public ResponseEntity<List<AgentInvocation>> recentActivity(
            @RequestParam(required = false) String agent,
            @RequestParam(defaultValue = "50") int limit) {
        return ResponseEntity.ok(registryService.recentActivity(agent, limit));
    }

    /** Create a brand-new custom agent — no code, no deploy. See CreateAgentRequest. */
    @PostMapping("/agents")
    public ResponseEntity<?> createAgent(@RequestBody CreateAgentRequest request) {
        try {
            AgentRegistryEntry created = registryService.createCustomAgent(request);
            AgentOverview overview = registryService.getAgent(created.getId(), engine.getRegisteredAgents())
                    .orElseThrow(() -> new IllegalStateException("Just-created agent vanished: " + created.getId()));
            return ResponseEntity.ok(overview);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** Only custom agents can be deleted outright — built-in ones can only be disabled. */
    @DeleteMapping("/agents/{name}")
    public ResponseEntity<?> deleteAgent(@PathVariable String name) {
        try {
            registryService.deleteCustomAgent(name);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}
