package net.stoerr.minichatgpt.dto;

public record CanvasStateDto(
        String canvasMarkdown,
        String canvasUpdatedAt,
        String canvasUpdatedBy
) { }
