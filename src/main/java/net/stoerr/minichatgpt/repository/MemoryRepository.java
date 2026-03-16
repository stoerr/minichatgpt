package net.stoerr.minichatgpt.repository;

import java.util.List;
import java.util.Optional;
import net.stoerr.minichatgpt.model.MemoryEntity;
import net.stoerr.minichatgpt.model.MemoryScope;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemoryRepository extends JpaRepository<MemoryEntity, String> {

    @EntityGraph(attributePaths = "project")
    List<MemoryEntity> findByScopeOrderByUpdatedAtDesc(MemoryScope scope);

    @EntityGraph(attributePaths = "project")
    List<MemoryEntity> findByProject_IdAndScopeOrderByUpdatedAtDesc(String projectId, MemoryScope scope);

    @EntityGraph(attributePaths = "project")
    Optional<MemoryEntity> findWithProjectById(String id);
}
