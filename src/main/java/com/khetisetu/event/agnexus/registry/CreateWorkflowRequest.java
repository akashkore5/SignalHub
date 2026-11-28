package com.khetisetu.event.agnexus.registry;

import java.util.List;

/**
 * {@code steps} is the full chain in order, entry point first. Every name must already exist in
 * the agent registry (create the agent first, then the workflow) and no name may repeat.
 */
public record CreateWorkflowRequest(
        String name,
        String description,
        List<String> steps
) {}
