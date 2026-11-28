package com.khetisetu.event.agnexus.registry;

/**
 * Admin-submitted definition of a brand-new custom agent — no code, no deploy.
 * {@code name} must be unique and alphanumeric (becomes the agent's id, e.g. "WeatherBot").
 * {@code systemPrompt} is required: it's the agent's entire behavior since there's no hardcoded
 * Java class backing it — executed generically by CustomAgentNode.
 */
public record CreateAgentRequest(
        String name,
        String displayName,
        String description,
        String category,
        String systemPrompt,
        String preferredProvider,
        String preferredModel,
        String nextAgent
) {}
