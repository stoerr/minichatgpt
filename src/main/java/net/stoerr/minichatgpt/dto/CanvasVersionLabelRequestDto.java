package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.Size;

/**
 * DTO for setting or clearing the label of a canvas history entry. A null or blank label clears it.
 */
public record CanvasVersionLabelRequestDto(@Size(max = 200) String label) { }
