package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.NotNull;

/**
 * DTO for updating an existing memory entry.
 */
public record MemoryUpdateRequestDto(
        String summary,
        @NotNull String content
) { }
