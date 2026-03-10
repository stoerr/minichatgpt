package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.NotBlank;

public record MoveConversationRequestDto(@NotBlank String projectId) { }
