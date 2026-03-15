package net.stoerr.minichatgpt.repository;

import java.util.List;
import java.util.Optional;
import net.stoerr.minichatgpt.model.ConversationEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for conversation persistence operations.
 */
public interface ConversationRepository extends JpaRepository<ConversationEntity, String> {

    List<ConversationEntity> findAllByOrderByFavoriteDescUpdatedAtDesc();

    List<ConversationEntity> findByProject_IdOrderByFavoriteDescUpdatedAtDesc(String projectId);

    List<ConversationEntity> findByLinkedDocumentId(String linkedDocumentId);

    @EntityGraph(attributePaths = "project")
    Optional<ConversationEntity> findWithProjectById(String id);
}
