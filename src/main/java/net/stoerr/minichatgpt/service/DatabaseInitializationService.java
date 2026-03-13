package net.stoerr.minichatgpt.service;

import java.time.Instant;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.ProjectRepository;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ensures required application data exists after startup.
 */
@Service
public class DatabaseInitializationService {

    public static final String DEFAULT_PROJECT_ID = "default";

    private final ProjectRepository projectRepository;

    public DatabaseInitializationService(ProjectRepository projectRepository) {
        this.projectRepository = projectRepository;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initialize() {
        ensureDefaultProject();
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
