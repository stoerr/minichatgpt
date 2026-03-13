package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * DTO for creating a synced knowledge base file.
 */
public record SyncFileCreateRequestDto(
        @NotBlank String path,
        @NotBlank String md5,
        @NotBlank String contentBase64
) { }
