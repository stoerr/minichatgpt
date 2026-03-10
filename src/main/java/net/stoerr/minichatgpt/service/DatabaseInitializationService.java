package net.stoerr.minichatgpt.service;

import java.time.Instant;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.ProjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DatabaseInitializationService {

    public static final String DEFAULT_PROJECT_ID = "default";

    private final ProjectRepository projectRepository;

    public DatabaseInitializationService(ProjectRepository projectRepository) {
        this.projectRepository = projectRepository;
    }

    @Transactional
    public void ensureDefaultProject() {
        if (projectRepository.existsById(DEFAULT_PROJECT_ID)) {
            return;
        }
        Instant now = Instant.now();
        ProjectEntity project = new ProjectEntity();
        project.setId(DEFAULT_PROJECT_ID);
        project.setName("Default");
        project.setDescription("");
        project.setNotes("");
        project.setSystemPrompt("");
        project.setCreatedAt(now);
        project.setUpdatedAt(now);
        projectRepository.save(project);
    }
}
