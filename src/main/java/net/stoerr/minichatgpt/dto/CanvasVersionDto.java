package net.stoerr.minichatgpt.dto;

/**
 * A recorded canvas version ("conscious point") in a conversation's history.
 */
public record CanvasVersionDto(
        int version,
        String updatedBy,
        String updatedAt,
        String canvasMarkdown,
        String label
) { }
