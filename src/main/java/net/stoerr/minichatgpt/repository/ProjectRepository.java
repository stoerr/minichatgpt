package net.stoerr.minichatgpt.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import net.stoerr.minichatgpt.model.ProjectEntity;

public interface ProjectRepository extends JpaRepository<ProjectEntity, String> {
    List<ProjectEntity> findAllByOrderByNameAsc();
}
