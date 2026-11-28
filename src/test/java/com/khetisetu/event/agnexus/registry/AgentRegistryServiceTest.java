package com.khetisetu.event.agnexus.registry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * Before this, a registry entry for RouterAgent/GeneralChatAgent could be edited to
 * enabled=false through the admin API and the chat graph would have nowhere to route to —
 * these pin that the service itself refuses the edit, and that an agent with no registry
 * entry yet (not seeded) fails OPEN rather than silently breaking chat.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AgentRegistryServiceTest {

    @Mock private AgentRegistryRepository registryRepository;
    @Mock private AgentStatsRepository statsRepository;
    @Mock private AgentInvocationRepository invocationRepository;
    @Mock private MongoTemplate mongoTemplate;

    @InjectMocks
    private AgentRegistryService service;

    @Test
    void protectedAgentsCannotBeDisabled() {
        AgentRegistryEntry router = AgentRegistryEntry.builder().id("RouterAgent").enabled(true).build();
        when(registryRepository.findById("RouterAgent")).thenReturn(Optional.of(router));

        UpdateAgentRequest disable = new UpdateAgentRequest(false, null, null, null, null, null, null, null, null, null);

        assertThrows(IllegalArgumentException.class, () -> service.updateAgent("RouterAgent", disable));
    }

    @Test
    void protectedAgentsAreAlwaysEnabledRegardlessOfRegistryState() {
        // Even if some stale/bad data in Mongo somehow has it disabled, the hardcoded
        // protected-agent check must win — chat can never be left with no entry point.
        when(registryRepository.findById("GeneralChatAgent"))
                .thenReturn(Optional.of(AgentRegistryEntry.builder().id("GeneralChatAgent").enabled(false).build()));

        assertTrue(service.isEnabled("GeneralChatAgent"));
    }

    @Test
    void unknownAgentFailsOpen() {
        when(registryRepository.findById("NotYetSeededAgent")).thenReturn(Optional.empty());

        assertTrue(service.isEnabled("NotYetSeededAgent"));
    }

    @Test
    void ordinaryAgentCanBeDisabled() {
        AgentRegistryEntry market = AgentRegistryEntry.builder().id("MarketAgent").enabled(true).build();
        when(registryRepository.findById("MarketAgent")).thenReturn(Optional.of(market));
        when(registryRepository.save(market)).thenReturn(market);

        service.updateAgent("MarketAgent", new UpdateAgentRequest(false, null, null, null, null, null, null, null, null, null));

        assertFalse(market.isEnabled());
    }

    @Test
    void ensureSeededDoesNotOverwriteExistingEntry() {
        when(registryRepository.existsById("MarketAgent")).thenReturn(true);

        service.ensureSeeded("MarketAgent", "Market Prices", "desc", "Advisory");

        org.mockito.Mockito.verify(registryRepository, org.mockito.Mockito.never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void listAgentsMarksLiveFlagFromEngineRegisteredSet() {
        when(registryRepository.findAll()).thenReturn(java.util.List.of(
                AgentRegistryEntry.builder().id("MarketAgent").enabled(true).build(),
                AgentRegistryEntry.builder().id("RetiredAgent").enabled(true).build()));
        when(statsRepository.findAll()).thenReturn(java.util.List.of());

        var overviews = service.listAgents(Set.of("MarketAgent"));

        assertEquals(2, overviews.size());
        assertTrue(overviews.stream().filter(o -> o.getName().equals("MarketAgent")).findFirst().get().isLive());
        assertFalse(overviews.stream().filter(o -> o.getName().equals("RetiredAgent")).findFirst().get().isLive());
    }

    @Test
    void createCustomAgentRejectsInvalidName() {
        var req = new CreateAgentRequest("1BadName", "x", "x", "Custom", "prompt", null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.createCustomAgent(req));
    }

    @Test
    void createCustomAgentRejectsMissingPrompt() {
        var req = new CreateAgentRequest("WeatherBot", "x", "x", "Custom", null, null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.createCustomAgent(req));
    }

    @Test
    void createCustomAgentRejectsDuplicateName() {
        when(registryRepository.existsById("WeatherBot")).thenReturn(true);
        var req = new CreateAgentRequest("WeatherBot", "x", "x", "Custom", "prompt", null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.createCustomAgent(req));
    }

    @Test
    void createCustomAgentSucceedsWithValidInput() {
        when(registryRepository.existsById("WeatherBot")).thenReturn(false);
        when(registryRepository.save(org.mockito.ArgumentMatchers.any())).thenAnswer(inv -> inv.getArgument(0));

        var req = new CreateAgentRequest("WeatherBot", "Weather Bot", "desc", "Custom", "You are a weather bot.", null, null, null);
        AgentRegistryEntry saved = service.createCustomAgent(req);

        assertEquals("WeatherBot", saved.getId());
        assertFalse(saved.isBuiltIn());
        assertTrue(saved.isEnabled());
    }

    @Test
    void deleteCustomAgentRefusesBuiltInAgent() {
        when(registryRepository.findById("MarketAgent"))
                .thenReturn(Optional.of(AgentRegistryEntry.builder().id("MarketAgent").builtIn(true).build()));

        assertThrows(IllegalArgumentException.class, () -> service.deleteCustomAgent("MarketAgent"));
    }
}
