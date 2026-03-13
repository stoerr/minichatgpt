package net.stoerr.minichatgpt.service;

import java.time.Instant;
import java.util.List;
import net.stoerr.minichatgpt.dto.ProjectUpsertRequestDto;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.ProjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

/**
 * Handles project creation, lookup, and updates.
 */
@Service
public class ProjectService {

    private final ProjectRepository projectRepository;

    public ProjectService(ProjectRepository projectRepository) {
        this.projectRepository = projectRepository;
    }

    @Transactional(readOnly = true)
    public List<ProjectEntity> listProjects() {
        return projectRepository.findAllByOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public ProjectEntity getProjectOrThrow(String projectId) {
        return projectRepository.findById(projectId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found"));
    }

    @Transactional
    public ProjectEntity createProject(ProjectUpsertRequestDto payload) {
        String name = payload.name().trim();
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Project name cannot be empty");
        }
        Instant now = Support.now();
        ProjectEntity entity = new ProjectEntity();
        entity.setId(Support.uuid());
        entity.setName(name);
        entity.setDescription(defaultString(payload.description()));
        entity.setNotes(defaultString(payload.notes()));
        entity.setSystemPrompt(defaultString(payload.systemPrompt()));
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        return projectRepository.save(entity);
    }

    @Transactional
    public ProjectEntity updateProject(String projectId, ProjectUpsertRequestDto payload) {
        ProjectEntity entity = getProjectOrThrow(projectId);
        String name = payload.name().trim();
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Project name cannot be empty");
        }
        entity.setName(name);
        entity.setDescription(defaultString(payload.description()));
        entity.setNotes(defaultString(payload.notes()));
        entity.setSystemPrompt(defaultString(payload.systemPrompt()));
        entity.setUpdatedAt(Support.now());
        return projectRepository.save(entity);
    }

    @Transactional
    public void deleteProject(String projectId) {
        if (DatabaseInitializationService.DEFAULT_PROJECT_ID.equals(projectId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Default project cannot be deleted");
        }
        ProjectEntity entity = getProjectOrThrow(projectId);
        projectRepository.delete(entity);
    }

    private String defaultString(String value) {
        return value == null ? "" : value;
    }
}
