package net.stoerr.minichatgpt.controller;

import jakarta.validation.Valid;
import java.util.List;
import net.stoerr.minichatgpt.dto.ProjectDto;
import net.stoerr.minichatgpt.dto.ProjectUpsertRequestDto;
import net.stoerr.minichatgpt.mapper.ProjectMapper;
import net.stoerr.minichatgpt.service.ProjectService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpStatus;

/**
 * Exposes project CRUD endpoints.
 */
@RestController
public class ProjectController {

    private final ProjectService projectService;
    private final ProjectMapper projectMapper;

    public ProjectController(ProjectService projectService, ProjectMapper projectMapper) {
        this.projectService = projectService;
        this.projectMapper = projectMapper;
    }

    @GetMapping("/api/projects")
    public List<ProjectDto> listProjects() {
        return projectService.listProjects().stream().map(projectMapper::toDto).toList();
    }

    @PostMapping("/api/projects")
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectDto createProject(@Valid @RequestBody ProjectUpsertRequestDto payload) {
        return projectMapper.toDto(projectService.createProject(payload));
    }

    @PutMapping("/api/projects/{projectId}")
    public ProjectDto updateProject(@PathVariable String projectId, @Valid @RequestBody ProjectUpsertRequestDto payload) {
        return projectMapper.toDto(projectService.updateProject(projectId, payload));
    }

    @DeleteMapping("/api/projects/{projectId}")
    public ResponseEntity<Void> deleteProject(@PathVariable String projectId) {
        projectService.deleteProject(projectId);
        return ResponseEntity.noContent().build();
    }
}
