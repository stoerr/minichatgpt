package net.stoerr.minichatgpt.dto;

/**
 * DTO for conversation canvas state.
 */
public record CanvasStateDto(
        String canvasMarkdown,
        String canvasUpdatedAt,
        String canvasUpdatedBy,
        LinkedDocumentDto linkedDocument
) { }
