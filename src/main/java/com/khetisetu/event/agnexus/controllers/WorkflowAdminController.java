package com.khetisetu.event.agnexus.controllers;

import com.khetisetu.event.agnexus.engine.AgentGraphEngine;
import com.khetisetu.event.agnexus.registry.AgentWorkflow;
import com.khetisetu.event.agnexus.registry.AgentWorkflowService;
import com.khetisetu.event.agnexus.registry.CreateWorkflowRequest;
import com.khetisetu.event.agnexus.registry.UpdateWorkflowRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Admin management of agent workflows (named, ordered agent chains). See
 * {@link com.khetisetu.event.agnexus.registry.AgentWorkflowService} for what a "workflow" actually
 * is — this controller just adds each step's live {@link com.khetisetu.event.agnexus.registry.AgentOverview}
 * to the response so the dashboard doesn't need a second round trip per step. Protected by
 * ApiKeyAuthFilter the same way as the rest of /api/agent/admin/**.
 */
@RestController
@RequestMapping("/api/agent/admin/workflows")
@RequiredArgsConstructor
public class WorkflowAdminController {

    private final AgentWorkflowService workflowService;
    private final com.khetisetu.event.agnexus.registry.AgentRegistryService registryService;
    private final AgentGraphEngine engine;

    public record StepView(String name, String displayName, boolean enabled, boolean builtIn, boolean live,
            boolean missing, boolean wired) {}

    public record WorkflowView(String id, String name, String description, boolean enabled,
            List<StepView> steps, Instant createdAt, Instant updatedAt) {}

    @GetMapping
    public ResponseEntity<List<WorkflowView>> listWorkflows() {
        return ResponseEntity.ok(workflowService.listWorkflows().stream().map(this::toView).collect(Collectors.toList()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<WorkflowView> getWorkflow(@PathVariable String id) {
        return workflowService.getWorkflow(id).map(w -> ResponseEntity.ok(toView(w)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<?> createWorkflow(@RequestBody CreateWorkflowRequest request) {
        try {
            return ResponseEntity.ok(toView(workflowService.createWorkflow(request)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateWorkflow(@PathVariable String id, @RequestBody UpdateWorkflowRequest request) {
        try {
            return ResponseEntity.ok(toView(workflowService.updateWorkflow(id, request)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteWorkflow(@PathVariable String id) {
        try {
            workflowService.deleteWorkflow(id);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    private WorkflowView toView(AgentWorkflow workflow) {
        var liveNames = engine.getRegisteredAgents();
        List<String> rawSteps = workflow.getSteps();
        List<StepView> steps = new java.util.ArrayList<>();
        for (int i = 0; i < rawSteps.size(); i++) {
            String name = rawSteps.get(i);
            String expectedNext = (i < rawSteps.size() - 1) ? rawSteps.get(i + 1) : null;
            var entry = registryService.findEntry(name);
            if (entry.isEmpty()) {
                steps.add(new StepView(name, name, false, false, false, true, false));
                continue;
            }
            // Someone may have hand-edited this agent's nextAgent from the registry's own edit
            // dialog since this workflow last saved — "wired" tells the dashboard the live chain
            // still matches what this workflow expects at this position.
            boolean wired = java.util.Objects.equals(entry.get().getNextAgent(), expectedNext);
            steps.add(new StepView(name, entry.get().getDisplayName(), entry.get().isEnabled(),
                    entry.get().isBuiltIn(), liveNames.contains(name), false, wired));
        }
        return new WorkflowView(workflow.getId(), workflow.getName(), workflow.getDescription(),
                workflow.isEnabled(), steps, workflow.getCreatedAt(), workflow.getUpdatedAt());
    }
}
