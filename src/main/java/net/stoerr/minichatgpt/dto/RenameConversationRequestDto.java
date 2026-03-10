package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RenameConversationRequestDto(@NotBlank @Size(max = 100) String title) { }
