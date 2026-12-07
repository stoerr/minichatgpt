package net.stoerr.minichatgpt.service;

import java.util.List;
import java.util.regex.Pattern;
import net.stoerr.minichatgpt.dto.SearchResultDto;
import net.stoerr.minichatgpt.mapper.ApiTimeMapper;
import net.stoerr.minichatgpt.repository.MessageRepository;
import net.stoerr.minichatgpt.repository.MessageSearchProjection;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Full-text search across all projects and conversations.
 *
 * <p>This is a deliberately simple first implementation ("Volltextsuche") that
 * matches the search term case-insensitively against the message content. It can
 * later be extended to a dedicated full-text index or to also search project and
 * conversation metadata.</p>
 */
@Service
public class SearchService {

    /** Upper bound on the number of search hits returned. */
    public static final int DEFAULT_LIMIT = 100;

    private static final Pattern MULTIPLE_WHITESPACE = Pattern.compile("\\s+");

    private final MessageRepository messageRepository;
    private final ApiTimeMapper timeMapper;

    public SearchService(MessageRepository messageRepository, ApiTimeMapper timeMapper) {
        this.messageRepository = messageRepository;
        this.timeMapper = timeMapper;
    }

    @Transactional(readOnly = true)
    public List<SearchResultDto> searchContent(String query, String projectId, int limit) {
        String term = normalize(query);
        if (term.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Search query cannot be empty");
        }
        // Escape LIKE wildcards so the search term is matched literally, then embed
        // the term in the LIKE pattern. The query is normalized to lower-case on the
        // database side via LOWER(content), so we lower-case here to match.
        String escaped = term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        String likePattern = "%" + escaped + "%";
        List<MessageSearchProjection> rows = messageRepository.searchContent(likePattern.toLowerCase(), projectId, limit);
        return rows.stream()
                .map(this::toDto)
                .toList();
    }

    private String normalize(String query) {
        return query == null ? "" : MULTIPLE_WHITESPACE.matcher(query.trim()).replaceAll(" ").strip();
    }

    private SearchResultDto toDto(MessageSearchProjection row) {
        return new SearchResultDto(
                row.getMessageId(),
                row.getRole(),
                row.getContent(),
                timeMapper.format(row.getCreatedAt() == null ? null : row.getCreatedAt().toInstant()),
                row.getConversationId(),
                row.getConversationTitle(),
                timeMapper.format(row.getConversationCreatedAt() == null ? null : row.getConversationCreatedAt().toInstant()),
                timeMapper.format(row.getConversationUpdatedAt() == null ? null : row.getConversationUpdatedAt().toInstant()),
                row.getConversationSize() == null ? 0L : row.getConversationSize().longValue(),
                row.getProjectId(),
                row.getProjectName()
        );
    }
}
