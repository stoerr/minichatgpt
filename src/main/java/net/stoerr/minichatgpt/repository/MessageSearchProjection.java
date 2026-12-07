package net.stoerr.minichatgpt.repository;

import java.time.OffsetDateTime;

/**
 * Lightweight projection of a message and its conversation/project context,
 * returned by full-text search queries.
 */
public interface MessageSearchProjection {

    Long getMessageId();

    String getRole();

    String getContent();

    OffsetDateTime getCreatedAt();

    String getConversationId();

    String getConversationTitle();

    OffsetDateTime getConversationCreatedAt();

    OffsetDateTime getConversationUpdatedAt();

    /** Total size (in characters) of the conversation, including its canvas. */
    Number getConversationSize();

    String getProjectId();

    String getProjectName();
}
