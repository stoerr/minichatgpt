package net.stoerr.minichatgpt.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AdvisorDto(
    String id,
    String icon,
    String name,
    @JsonProperty("system_prompt")
    String systemPrompt,
    boolean enabled
) {}
