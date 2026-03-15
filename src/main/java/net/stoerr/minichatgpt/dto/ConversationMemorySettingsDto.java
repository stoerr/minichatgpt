package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.NotNull;
import net.stoerr.minichatgpt.model.MemoryScope;

public record ConversationMemorySettingsDto(
        @NotNull MemoryScope memoryScope,
        boolean automaticMemoryRead,
        boolean memoryWriteEnabled
) { }
