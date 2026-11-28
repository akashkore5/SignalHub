package com.khetisetu.event.agnexus.registry;

import java.util.List;

/** Any field left null is left unchanged. Passing {@code steps} replaces the entire chain. */
public record UpdateWorkflowRequest(
        String name,
        String description,
        List<String> steps,
        Boolean enabled
) {}
