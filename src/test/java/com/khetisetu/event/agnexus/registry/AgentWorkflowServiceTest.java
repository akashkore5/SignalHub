package com.khetisetu.event.agnexus.registry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * A workflow is only ever a named view over {@link AgentRegistryEntry#getNextAgent()} — these
 * pin that creating/editing/deleting one actually writes the right chain through to the
 * registry (via {@link AgentRegistryService#updateAgent}), that the last step always ends up
 * terminal, and that the validation guards (unknown agent, duplicate step, step already claimed
 * by another workflow) actually block a save rather than silently corrupting another chain.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AgentWorkflowServiceTest {

    @Mock private AgentWorkflowRepository workflowRepository;
    @Mock private AgentRegistryRepository registryRepository;
    @Mock private AgentRegistryService registryService;

    @InjectMocks
    private AgentWorkflowService service;

    private void knownAgents(String... names) {
        for (String n : names) {
            when(registryRepository.existsById(n)).thenReturn(true);
        }
    }

    @Test
    void createWorkflowRejectsBlankName() {
        var req = new CreateWorkflowRequest("  ", "d", List.of("A"));
        assertThrows(IllegalArgumentException.class, () -> service.createWorkflow(req));
    }

    @Test
    void createWorkflowRejectsDuplicateName() {
        when(workflowRepository.existsByName("Onboarding")).thenReturn(true);
        var req = new CreateWorkflowRequest("Onboarding", "d", List.of("A"));
        assertThrows(IllegalArgumentException.class, () -> service.createWorkflow(req));
    }

    @Test
    void createWorkflowRejectsEmptySteps() {
        var req = new CreateWorkflowRequest("Onboarding", "d", List.of());
        assertThrows(IllegalArgumentException.class, () -> service.createWorkflow(req));
    }

    @Test
    void createWorkflowRejectsUnknownAgentStep() {
        when(registryRepository.existsById("Ghost")).thenReturn(false);
        var req = new CreateWorkflowRequest("Onboarding", "d", List.of("Ghost"));
        assertThrows(IllegalArgumentException.class, () -> service.createWorkflow(req));
    }

    @Test
    void createWorkflowRejectsDuplicateStepWithinSameWorkflow() {
        knownAgents("WeatherBot");
        var req = new CreateWorkflowRequest("Onboarding", "d", List.of("WeatherBot", "WeatherBot"));
        assertThrows(IllegalArgumentException.class, () -> service.createWorkflow(req));
    }

    @Test
    void createWorkflowRejectsStepClaimedByAnotherWorkflow() {
        knownAgents("WeatherBot", "AdvisoryAgent");
        when(workflowRepository.findAll()).thenReturn(List.of(
                AgentWorkflow.builder().id("w1").name("Existing").steps(List.of("WeatherBot")).build()));

        var req = new CreateWorkflowRequest("New", "d", List.of("WeatherBot", "AdvisoryAgent"));
        assertThrows(IllegalArgumentException.class, () -> service.createWorkflow(req));
    }

    @Test
    void createWorkflowWiresChainAndLeavesLastStepTerminal() {
        knownAgents("WeatherBot", "AdvisoryAgent", "MarketAgent");
        when(workflowRepository.findAll()).thenReturn(List.of());
        when(workflowRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var req = new CreateWorkflowRequest("Onboarding", "d",
                List.of("WeatherBot", "AdvisoryAgent", "MarketAgent"));
        AgentWorkflow saved = service.createWorkflow(req);

        assertEquals(List.of("WeatherBot", "AdvisoryAgent", "MarketAgent"), saved.getSteps());
        assertTrue(saved.isEnabled());

        ArgumentCaptor<UpdateAgentRequest> captor = ArgumentCaptor.forClass(UpdateAgentRequest.class);
        verify(registryService, times(3)).updateAgent(anyString(), captor.capture());
        List<UpdateAgentRequest> calls = captor.getAllValues();
        assertEquals("AdvisoryAgent", calls.get(0).nextAgent());
        assertEquals("MarketAgent", calls.get(1).nextAgent());
        assertEquals("", calls.get(2).nextAgent()); // last step cleared to terminal
    }

    @Test
    void updateWorkflowUnwiresOldChainBeforeWiringNew() {
        knownAgents("WeatherBot", "AdvisoryAgent", "MarketAgent");
        AgentWorkflow existing = AgentWorkflow.builder().id("w1").name("Onboarding")
                .steps(List.of("WeatherBot", "AdvisoryAgent")).enabled(true).build();
        when(workflowRepository.findById("w1")).thenReturn(Optional.of(existing));
        when(workflowRepository.findAll()).thenReturn(List.of(existing));
        when(workflowRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var req = new UpdateWorkflowRequest(null, null, List.of("WeatherBot", "MarketAgent"), null);
        AgentWorkflow saved = service.updateWorkflow("w1", req);

        assertEquals(List.of("WeatherBot", "MarketAgent"), saved.getSteps());

        ArgumentCaptor<UpdateAgentRequest> captor = ArgumentCaptor.forClass(UpdateAgentRequest.class);
        verify(registryService, times(4)).updateAgent(anyString(), captor.capture());
        // First two calls unwire the old chain (WeatherBot, AdvisoryAgent -> terminal)...
        assertEquals("", captor.getAllValues().get(0).nextAgent());
        assertEquals("", captor.getAllValues().get(1).nextAgent());
        // ...then the new chain is wired: WeatherBot -> MarketAgent -> terminal.
        assertEquals("MarketAgent", captor.getAllValues().get(2).nextAgent());
        assertEquals("", captor.getAllValues().get(3).nextAgent());
    }

    @Test
    void deleteWorkflowUnwiresEveryStep() {
        AgentWorkflow existing = AgentWorkflow.builder().id("w1").name("Onboarding")
                .steps(List.of("WeatherBot", "AdvisoryAgent")).build();
        when(workflowRepository.findById("w1")).thenReturn(Optional.of(existing));

        service.deleteWorkflow("w1");

        verify(registryService).updateAgent(eq("WeatherBot"), any());
        verify(registryService).updateAgent(eq("AdvisoryAgent"), any());
        verify(workflowRepository).deleteById("w1");
    }
}
