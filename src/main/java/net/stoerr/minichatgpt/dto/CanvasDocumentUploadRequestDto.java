package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.Size;

/**
 * DTO for uploading canvas content into the project document store.
 */
public record CanvasDocumentUploadRequestDto(
        String documentId,
        @Size(max = 500) String newDocumentName
) { }
