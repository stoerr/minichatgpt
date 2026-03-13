package net.stoerr.minichatgpt.repository;

import java.util.List;
import net.stoerr.minichatgpt.model.MessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for message persistence operations.
 */
public interface MessageRepository extends JpaRepository<MessageEntity, Long> {
    List<MessageEntity> findByConversation_IdOrderByIdAsc(String conversationId);
    void deleteByConversation_Id(String conversationId);
}
