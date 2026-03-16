package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.NotNull;
import net.stoerr.minichatgpt.model.MemoryScope;

/**
 * DTO for creating a memory entry from the management dialog.
 */
public record MemoryCreateRequestDto(
        @NotNull MemoryScope scope,
        String projectId,
        String summary,
        @NotNull String content
) { }
