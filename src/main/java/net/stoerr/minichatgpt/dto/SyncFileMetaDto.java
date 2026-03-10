package net.stoerr.minichatgpt.dto;

public record SyncFileMetaDto(
        String id,
        String path,
        String md5,
        long size,
        String updatedAt
) { }
