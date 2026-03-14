package net.stoerr.minichatgpt.mapper;

import net.stoerr.minichatgpt.dto.DocumentChunkDto;
import net.stoerr.minichatgpt.dto.DocumentDetailDto;
import net.stoerr.minichatgpt.dto.DocumentSummaryDto;
import net.stoerr.minichatgpt.dto.LinkedDocumentDto;
import net.stoerr.minichatgpt.model.DocumentChunkEntity;
import net.stoerr.minichatgpt.model.DocumentEntity;
import org.springframework.stereotype.Component;

/**
 * Maps document entities to API DTOs.
 */
@Component
public class DocumentMapper {

    private final ApiTimeMapper timeMapper;

    public DocumentMapper(ApiTimeMapper timeMapper) {
        this.timeMapper = timeMapper;
    }

    public DocumentSummaryDto toSummary(DocumentEntity entity) {
        return new DocumentSummaryDto(
                entity.getId(),
                entity.getProject().getId(),
                entity.getName(),
                entity.getOriginalFilename(),
                entity.getMimeType(),
                entity.getSize(),
                entity.getSummary(),
                timeMapper.format(entity.getCreatedAt()),
                timeMapper.format(entity.getUpdatedAt())
        );
    }

    public DocumentDetailDto toDetail(DocumentEntity entity) {
        return new DocumentDetailDto(
                entity.getId(),
                entity.getProject().getId(),
                entity.getName(),
                entity.getOriginalFilename(),
                entity.getMimeType(),
                entity.getSize(),
                entity.getSummary(),
                timeMapper.format(entity.getCreatedAt()),
                timeMapper.format(entity.getUpdatedAt()),
                entity.getContent()
        );
    }

    public LinkedDocumentDto toLinked(DocumentEntity entity) {
        return new LinkedDocumentDto(
                entity.getId(),
                entity.getName(),
                timeMapper.format(entity.getUpdatedAt())
        );
    }

    public DocumentChunkDto toChunk(DocumentChunkEntity entity) {
        return new DocumentChunkDto(
                entity.getId(),
                entity.getDocument().getId(),
                entity.getProject().getId(),
                entity.getChunkIndex(),
                entity.getHeading(),
                entity.getSummary(),
                entity.getContent(),
                timeMapper.format(entity.getUpdatedAt())
        );
    }
}
