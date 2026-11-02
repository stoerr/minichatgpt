package net.stoerr.minichatgpt.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Request DTO for agent analysis endpoint.
 */
public record AgentAnalyzeRequestDto(
    List<AgentMessageDto> messages,
    @JsonProperty("system_prompt")
    String systemPrompt,
    @JsonProperty("project_system_prompt")
    String projectSystemPrompt,
    @JsonProperty("canvas_markdown")
    String canvasMarkdown
) {}
