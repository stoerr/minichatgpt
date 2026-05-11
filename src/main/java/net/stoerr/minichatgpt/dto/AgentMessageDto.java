package net.stoerr.minichatgpt.dto;

/**
 * Message data for agent analysis.
 */
public record AgentMessageDto(
    String role,
    String content
) {}
