package net.stoerr.minichatgpt.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Request DTO for advisor analysis endpoint.
 */
public record AdvisorAnalyzeRequestDto(
    List<AdvisorMessageDto> messages,
    @JsonProperty("system_prompt")
    String systemPrompt,
    @JsonProperty("project_system_prompt")
    String projectSystemPrompt,
    @JsonProperty("canvas_markdown")
    String canvasMarkdown
) {}
