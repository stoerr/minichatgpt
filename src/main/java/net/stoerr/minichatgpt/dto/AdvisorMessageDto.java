package net.stoerr.minichatgpt.dto;

/**
 * Message data for advisor analysis.
 */
public record AdvisorMessageDto(
    String role,
    String content
) {}
