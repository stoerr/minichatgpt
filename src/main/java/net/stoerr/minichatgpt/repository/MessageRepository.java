package net.stoerr.minichatgpt.repository;

import java.util.List;
import net.stoerr.minichatgpt.model.MessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Repository for message persistence operations.
 */
public interface MessageRepository extends JpaRepository<MessageEntity, Long> {
    List<MessageEntity> findByConversation_IdOrderByIdAsc(String conversationId);
    void deleteByConversation_Id(String conversationId);

    /**
     * Full-text search over message content joined with conversation and project,
     * returning enough data to navigate to each matching message.
     *
     * <p>Whitespace (spaces, tabs, newlines) is normalized to a single space on both
     * the content and the search term, so different whitespace layouts still match.</p>
     *
     * @param queryLower the search term lower-cased, with whitespace collapsed to single spaces
     * @param projectId  restrict results to one project, or {@code null} to search all projects
     * @param limit      maximum number of results
     */
    @Query(value = """
            select m.id as messageId,
                   m.role as role,
                   cast(m.content as varchar) as content,
                   m.created_at as createdAt,
                   c.id as conversationId,
                   c.title as conversationTitle,
                   c.created_at as conversationCreatedAt,
                   c.updated_at as conversationUpdatedAt,
                   (select coalesce(sum(length(cast(m2.content as varchar))), 0) + length(c.canvas_markdown)
                    from messages m2 where m2.conversation_id = c.id) as conversationSize,
                   p.id as projectId,
                   p.name as projectName
            from messages m
              join conversations c on c.id = m.conversation_id
              join projects p on p.id = c.project_id
            where regexp_replace(lower(m.content), '\\s+', ' ', 'g') like :queryLower escape '\\'
              and (:projectId is null or p.id = :projectId)
            order by c.updated_at desc, m.created_at desc
            """, nativeQuery = true)
    List<MessageSearchProjection> searchContent(@Param("queryLower") String queryLower,
                                                @Param("projectId") String projectId,
                                                @Param("limit") int limit);
}
