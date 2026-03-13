package net.stoerr.minichatgpt.dto;

/**
 * DTO for project details.
 */
public record ProjectDto(
        String id,
        String name,
        String description,
        String notes,
        String systemPrompt,
        boolean isDefault,
        String createdAt,
        String updatedAt
) { }
