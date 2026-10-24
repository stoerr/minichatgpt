package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * DTO for project create and update requests.
 */
public record ProjectUpsertRequestDto(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 2000) String description,
        @Size(max = 4000) String notes,
        @Size(max = 100000) String systemPrompt
) { }
