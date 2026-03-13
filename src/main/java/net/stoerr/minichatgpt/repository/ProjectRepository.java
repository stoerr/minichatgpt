package net.stoerr.minichatgpt.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import net.stoerr.minichatgpt.model.ProjectEntity;

/**
 * Repository for project persistence operations.
 */
public interface ProjectRepository extends JpaRepository<ProjectEntity, String> {
    List<ProjectEntity> findAllByOrderByNameAsc();
}
