package net.stoerr.minichatgpt.repository;

import java.util.List;
import net.stoerr.minichatgpt.model.DocumentChunkEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for document chunk persistence operations.
 */
public interface DocumentChunkRepository extends JpaRepository<DocumentChunkEntity, String> {
    List<DocumentChunkEntity> findByDocument_IdOrderByChunkIndexAsc(String documentId);
    List<DocumentChunkEntity> findByProject_Id(String projectId);
    boolean existsByProject_Id(String projectId);
    void deleteByDocument_Id(String documentId);
}
