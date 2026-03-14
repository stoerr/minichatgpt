package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * DTO for loading a project document into the canvas.
 */
public record CanvasDocumentLoadRequestDto(
        @NotBlank String documentId
) { }
