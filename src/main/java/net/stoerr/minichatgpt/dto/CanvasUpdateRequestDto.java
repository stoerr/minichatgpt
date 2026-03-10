package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.Size;

public record CanvasUpdateRequestDto(@Size(max = 200000) String canvasMarkdown) { }
