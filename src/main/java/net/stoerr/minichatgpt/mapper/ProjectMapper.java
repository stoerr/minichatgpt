package net.stoerr.minichatgpt.mapper;

import net.stoerr.minichatgpt.dto.ProjectDto;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.service.DatabaseInitializationService;
import org.springframework.stereotype.Component;

/**
 * Maps project entities to API DTOs.
 */
@Component
public class ProjectMapper {

    private final ApiTimeMapper timeMapper;

    public ProjectMapper(ApiTimeMapper timeMapper) {
        this.timeMapper = timeMapper;
    }

    public ProjectDto toDto(ProjectEntity entity) {
        return new ProjectDto(
                entity.getId(),
                entity.getName(),
                entity.getDescription(),
                entity.getNotes(),
                entity.getSystemPrompt(),
                DatabaseInitializationService.DEFAULT_PROJECT_ID.equals(entity.getId()),
                timeMapper.format(entity.getCreatedAt()),
                timeMapper.format(entity.getUpdatedAt())
        );
    }
}
