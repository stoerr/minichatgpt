package net.stoerr.minichatgpt.dto;

/**
 * A single full-text search hit across all conversations and projects.
 *
 * @param messageId          id of the matching message
 * @param role               message role (user / assistant / tool)
 * @param content            full message content
 * @param createdAt          message timestamp (ISO-8601)
 * @param conversationId     id of the conversation containing the message
 * @param conversationTitle  title of the conversation
 * @param conversationUpdatedAt timestamp of the last conversation update (ISO-8601)
 * @param projectId          id of the owning project
 * @param projectName        name of the owning project
 */
public record SearchResultDto(
        Long messageId,
        String role,
        String content,
        String createdAt,
        String conversationId,
        String conversationTitle,
        String conversationUpdatedAt,
        String projectId,
        String projectName
) { }
