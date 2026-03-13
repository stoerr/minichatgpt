package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.Size;

/**
 * DTO for canvas update requests.
 */
public record CanvasUpdateRequestDto(@Size(max = 200000) String canvasMarkdown) { }
