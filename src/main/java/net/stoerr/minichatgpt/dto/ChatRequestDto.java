package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import net.stoerr.minichatgpt.model.MemoryScope;

/**
 * DTO for chat requests.
 */
public record ChatRequestDto(
        String conversationId,
        String projectId,
        @NotBlank(message = "message must not be empty") String message,
        @Min(value = 0, message = "edit_from_index must be non-negative") Integer editFromIndex,
        @Min(value = 1, message = "edit_message_id must be positive") Long editMessageId,
        Boolean searchAgentEnabled,
        MemoryScope memoryScope,
        Boolean automaticMemoryRead,
        Boolean memoryWriteEnabled,
        @Size(max = 4000) String speechSystemPrompt,
        @Size(max = 200000) String canvasMarkdown,
        Boolean canvasEnabled,
        Boolean canvasAiEditEnabled,
        /** Chat provider override from the browser settings: "openai", "anthropic", or "auto" (use server default). */
        @Size(max = 20) String provider
) { }
