package net.stoerr.minichatgpt.dto;

public record SyncFileUpdateRequestDto(
        String md5,
        String contentBase64,
        String path
) { }
