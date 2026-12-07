package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import net.stoerr.minichatgpt.dto.SearchResultDto;
import net.stoerr.minichatgpt.mapper.ApiTimeMapper;
import net.stoerr.minichatgpt.repository.MessageRepository;
import net.stoerr.minichatgpt.repository.MessageSearchProjection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class SearchServiceTest {

    @Mock
    private MessageRepository messageRepository;

    private SearchService service;

    @BeforeEach
    void setUp() {
        service = new SearchService(messageRepository, new ApiTimeMapper());
    }

    @Test
    void searchContentMapsProjectionAndEscapesLikeWildcards() {
        MessageSearchProjection hit = projection(
                "msg-1", "user", "Hello, I love Volltextsuche in MiniChatGPT!",
                OffsetDateTime.parse("2026-01-01T00:00:00Z"),
                "conversation-1", "My chat",
                OffsetDateTime.parse("2025-12-31T00:00:00Z"),
                OffsetDateTime.parse("2026-01-02T00:00:00Z"), 1234,
                "project-1", "Work"
        );
        // The query should be trimmed, inner whitespace collapsed, and LIKE wildcards escaped.
        when(messageRepository.searchContent(anyString(), any(), anyInt())).thenAnswer(invocation -> {
            String pattern = invocation.getArgument(0);
            assertThat(pattern).isEqualTo("%search%").as("query is lower-cased and wrapped in LIKE pattern");
            return List.of(hit);
        });

        List<SearchResultDto> results = service.searchContent("  Search  ", null, SearchService.DEFAULT_LIMIT);

        assertThat(results).hasSize(1);
        SearchResultDto dto = results.get(0);
        assertThat(dto.messageId()).isEqualTo(42L);
        assertThat(dto.role()).isEqualTo("user");
        assertThat(dto.content()).contains("Volltextsuche");
        assertThat(dto.conversationId()).isEqualTo("conversation-1");
        assertThat(dto.conversationTitle()).isEqualTo("My chat");
        assertThat(dto.projectId()).isEqualTo("project-1");
        assertThat(dto.projectName()).isEqualTo("Work");
        assertThat(dto.createdAt()).isEqualTo("2026-01-01T00:00:00Z");
    }

    @Test
    void searchContentEscapesLikeSpecialCharactersInTerm() {
        java.util.concurrent.atomic.AtomicReference<String> captured = new java.util.concurrent.atomic.AtomicReference<>();
        org.mockito.Mockito.doAnswer(invocation -> {
            captured.set(invocation.getArgument(0));
            return List.of();
        }).when(messageRepository).searchContent(anyString(), any(), anyInt());

        // Underscore and percent must not act as LIKE wildcards.
        service.searchContent("100%_ready", null, SearchService.DEFAULT_LIMIT);

        assertThat(captured.get()).isEqualTo("%100\\%\\_ready%");
    }

    @Test
    void searchContentRejectsBlankQuery() {
        assertThatThrownBy(() -> service.searchContent("   ", null, SearchService.DEFAULT_LIMIT))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Search query cannot be empty");
    }

    @Test
    void searchContentForwardsProjectIdFilter() {
        java.util.concurrent.atomic.AtomicReference<String> captured = new java.util.concurrent.atomic.AtomicReference<>();
        org.mockito.Mockito.doAnswer(invocation -> {
            captured.set(invocation.getArgument(1));
            return List.of();
        }).when(messageRepository).searchContent(anyString(), any(), anyInt());

        service.searchContent("some term", "project-7", SearchService.DEFAULT_LIMIT);

        assertThat(captured.get()).isEqualTo("project-7");
    }

    private MessageSearchProjection projection(
            String messageId, String role, String content, OffsetDateTime createdAt,
            String conversationId, String conversationTitle, OffsetDateTime conversationCreatedAt,
            OffsetDateTime conversationUpdatedAt, long conversationSize,
            String projectId, String projectName
    ) {
        return new MessageSearchProjection() {
            @Override public Long getMessageId() { return 42L; }
            @Override public String getRole() { return role; }
            @Override public String getContent() { return content; }
            @Override public OffsetDateTime getCreatedAt() { return createdAt; }
            @Override public String getConversationId() { return conversationId; }
            @Override public String getConversationTitle() { return conversationTitle; }
            @Override public OffsetDateTime getConversationCreatedAt() { return conversationCreatedAt; }
            @Override public OffsetDateTime getConversationUpdatedAt() { return conversationUpdatedAt; }
            @Override public Number getConversationSize() { return conversationSize; }
            @Override public String getProjectId() { return projectId; }
            @Override public String getProjectName() { return projectName; }
        };
    }
}
