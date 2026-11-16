package net.stoerr.minichatgpt.repository;

import java.util.List;
import java.util.Optional;
import net.stoerr.minichatgpt.model.CanvasVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CanvasVersionRepository extends JpaRepository<CanvasVersionEntity, Long> {

    Optional<CanvasVersionEntity> findTopByConversationIdOrderByVersionDesc(String conversationId);

    Optional<CanvasVersionEntity> findTopByConversationIdOrderByVersionAsc(String conversationId);

    Optional<CanvasVersionEntity> findByConversationIdAndVersion(String conversationId, int version);

    List<CanvasVersionEntity> findByConversationIdOrderByVersionDesc(String conversationId);

    long countByConversationId(String conversationId);

    void deleteByConversationId(String conversationId);
}
