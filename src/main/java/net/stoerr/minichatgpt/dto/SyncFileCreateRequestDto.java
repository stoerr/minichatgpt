package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.NotBlank;

public record SyncFileCreateRequestDto(
        @NotBlank String path,
        @NotBlank String md5,
        @NotBlank String contentBase64
) { }
