package com.khetisetu.event.agnexus.registry;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Named, ordered chains of agents — a management layer over {@link AgentRegistryEntry#getNextAgent()},
 * the field the graph engine already reads for "simple fixed two-step chaining" (per the field's
 * own javadoc). A workflow owns the {@code nextAgent} wiring of every step except the last, which
 * is always left terminal (cleared) unless some other workflow claims it. Deliberately has no
 * effect on anything the engine does at request time — it only ever writes through to the same
 * registry entries {@link AgentRegistryService#updateAgent} already edits one at a time.
 *
 * <p><b>Known limitation:</b> a step can only belong to one enabled workflow at a time — reusing
 * an agent as a non-entry step in two workflows would make whichever is saved last win the wiring
 * race. {@link #assertStepsNotClaimed} rejects that at save time rather than silently clobbering.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgentWorkflowService {

    private final AgentWorkflowRepository workflowRepository;
    private final AgentRegistryRepository registryRepository;
    private final AgentRegistryService registryService;

    public List<AgentWorkflow> listWorkflows() {
        return workflowRepository.findAll().stream()
                .sorted((a, b) -> a.getName().compareToIgnoreCase(b.getName()))
                .collect(Collectors.toList());
    }

    public Optional<AgentWorkflow> getWorkflow(String id) {
        return workflowRepository.findById(id);
    }

    public AgentWorkflow createWorkflow(CreateWorkflowRequest request) {
        String name = request.name();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Workflow name is required");
        }
        if (workflowRepository.existsByName(name)) {
            throw new IllegalArgumentException("A workflow named '" + name + "' already exists");
        }
        List<String> steps = validateSteps(request.steps());
        assertStepsNotClaimed(steps, null);

        wireChain(steps);

        AgentWorkflow workflow = AgentWorkflow.builder()
                .id(UUID.randomUUID().toString())
                .name(name)
                .description(request.description())
                .steps(steps)
                .enabled(true)
                .build();
        AgentWorkflow saved = workflowRepository.save(workflow);
        log.info("Workflow '{}' created with {} step(s)", name, steps.size());
        return saved;
    }

    public AgentWorkflow updateWorkflow(String id, UpdateWorkflowRequest request) {
        AgentWorkflow workflow = workflowRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown workflow: " + id));

        if (request.name() != null && !request.name().isBlank() && !request.name().equals(workflow.getName())) {
            if (workflowRepository.existsByName(request.name())) {
                throw new IllegalArgumentException("A workflow named '" + request.name() + "' already exists");
            }
            workflow.setName(request.name());
        }
        if (request.description() != null) {
            workflow.setDescription(request.description());
        }
        if (request.enabled() != null) {
            workflow.setEnabled(request.enabled());
        }
        if (request.steps() != null) {
            List<String> newSteps = validateSteps(request.steps());
            assertStepsNotClaimed(newSteps, workflow.getId());

            // Unwire the old chain first so a removed/reordered step doesn't keep pointing
            // somewhere this workflow no longer intends, then wire the new chain fresh.
            unwireChain(workflow.getSteps());
            wireChain(newSteps);
            workflow.setSteps(newSteps);
        }
        workflow.setUpdatedAt(Instant.now());
        AgentWorkflow saved = workflowRepository.save(workflow);
        log.info("Workflow '{}' updated", saved.getName());
        return saved;
    }

    public void deleteWorkflow(String id) {
        AgentWorkflow workflow = workflowRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown workflow: " + id));
        unwireChain(workflow.getSteps());
        workflowRepository.deleteById(id);
        log.info("Workflow '{}' deleted", workflow.getName());
    }

    private List<String> validateSteps(List<String> rawSteps) {
        if (rawSteps == null || rawSteps.isEmpty()) {
            throw new IllegalArgumentException("A workflow needs at least one step");
        }
        List<String> steps = rawSteps.stream().filter(s -> s != null && !s.isBlank()).collect(Collectors.toList());
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("A workflow needs at least one step");
        }
        if (steps.size() != steps.stream().distinct().count()) {
            throw new IllegalArgumentException("The same agent can't appear twice in one workflow");
        }
        for (String step : steps) {
            if (!registryRepository.existsById(step)) {
                throw new IllegalArgumentException("Unknown agent in workflow steps: " + step);
            }
        }
        return steps;
    }

    /** Rejects a step list that would re-wire an agent another (different) workflow already owns. */
    private void assertStepsNotClaimed(List<String> steps, String excludeWorkflowId) {
        List<AgentWorkflow> others = workflowRepository.findAll().stream()
                .filter(w -> !w.getId().equals(excludeWorkflowId))
                .collect(Collectors.toList());
        for (String step : steps) {
            for (AgentWorkflow other : others) {
                if (other.getSteps() != null && other.getSteps().contains(step)) {
                    throw new IllegalArgumentException(
                            "'" + step + "' is already a step of workflow '" + other.getName() + "'");
                }
            }
        }
    }

    private void wireChain(List<String> steps) {
        for (int i = 0; i < steps.size(); i++) {
            String next = (i < steps.size() - 1) ? steps.get(i + 1) : "";
            registryService.updateAgent(steps.get(i), new UpdateAgentRequest(
                    null, null, null, null, null, null, null, next, null, null));
        }
    }

    private void unwireChain(List<String> steps) {
        if (steps == null) return;
        for (String step : new ArrayList<>(steps)) {
            try {
                registryService.updateAgent(step, new UpdateAgentRequest(
                        null, null, null, null, null, null, null, "", null, null));
            } catch (IllegalArgumentException e) {
                // Agent may have been deleted independently since — nothing left to unwire.
                log.warn("Could not unwire workflow step '{}': {}", step, e.getMessage());
            }
        }
    }
}
