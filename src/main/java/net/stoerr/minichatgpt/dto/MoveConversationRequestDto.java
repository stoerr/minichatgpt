package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * DTO for moving a conversation to another project.
 */
public record MoveConversationRequestDto(@NotBlank String projectId) { }
