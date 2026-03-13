package net.stoerr.minichatgpt.mapper;

import java.util.Base64;
import net.stoerr.minichatgpt.dto.SyncFileDetailDto;
import net.stoerr.minichatgpt.dto.SyncFileMetaDto;
import net.stoerr.minichatgpt.model.KnowledgeBaseFileEntity;
import org.springframework.stereotype.Component;

/**
 * Maps knowledge base file entities to sync DTOs.
 */
@Component
public class SyncFileMapper {

    private final ApiTimeMapper timeMapper;

    public SyncFileMapper(ApiTimeMapper timeMapper) {
        this.timeMapper = timeMapper;
    }

    public SyncFileMetaDto toMeta(KnowledgeBaseFileEntity entity) {
        return new SyncFileMetaDto(
                entity.getId(),
                entity.getPath(),
                entity.getMd5(),
                entity.getSize(),
                timeMapper.format(entity.getUpdatedAt())
        );
    }

    public SyncFileDetailDto toDetail(KnowledgeBaseFileEntity entity, boolean includeContent) {
        String content = includeContent ? Base64.getEncoder().encodeToString(entity.getContent()) : "";
        return new SyncFileDetailDto(
                entity.getId(),
                entity.getPath(),
                entity.getMd5(),
                entity.getSize(),
                timeMapper.format(entity.getUpdatedAt()),
                content
        );
    }
}
