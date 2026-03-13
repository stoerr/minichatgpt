package net.stoerr.minichatgpt.repository;

import java.util.List;
import java.util.Optional;
import net.stoerr.minichatgpt.model.DocumentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for document persistence operations.
 */
public interface DocumentRepository extends JpaRepository<DocumentEntity, String> {
    List<DocumentEntity> findByProject_IdOrderByUpdatedAtDesc(String projectId);
    Optional<DocumentEntity> findByIdAndProject_Id(String id, String projectId);
    Optional<DocumentEntity> findByKbFileId(String kbFileId);
    boolean existsByProject_Id(String projectId);
    void deleteByIdAndProject_Id(String id, String projectId);
}
