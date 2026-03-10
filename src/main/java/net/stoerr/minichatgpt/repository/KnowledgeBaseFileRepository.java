package net.stoerr.minichatgpt.repository;

import java.util.List;
import java.util.Optional;
import net.stoerr.minichatgpt.model.KnowledgeBaseFileEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KnowledgeBaseFileRepository extends JpaRepository<KnowledgeBaseFileEntity, String> {
    List<KnowledgeBaseFileEntity> findByProject_IdOrderByPathAsc(String projectId);
    Optional<KnowledgeBaseFileEntity> findByIdAndProject_Id(String id, String projectId);
    Optional<KnowledgeBaseFileEntity> findByProject_IdAndPath(String projectId, String path);
    void deleteByIdAndProject_Id(String id, String projectId);
}
