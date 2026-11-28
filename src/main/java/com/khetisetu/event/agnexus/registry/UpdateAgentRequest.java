package com.khetisetu.event.agnexus.registry;

/** Any field left null is left unchanged. */
public record UpdateAgentRequest(
        Boolean enabled,
        String displayName,
        String description,
        String category,
        String preferredProvider,
        String preferredModel,
        String systemPromptOverride,
        String nextAgent,
        Double alertErrorRateThreshold,
        Long alertLatencyMsThreshold
) {}
