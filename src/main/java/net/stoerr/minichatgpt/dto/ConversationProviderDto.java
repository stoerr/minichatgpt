package net.stoerr.minichatgpt.dto;

/**
 * Per-conversation chat provider override. Blank or {@code "auto"} means "use the
 * global/server default".
 */
public record ConversationProviderDto(
        String provider
) { }
