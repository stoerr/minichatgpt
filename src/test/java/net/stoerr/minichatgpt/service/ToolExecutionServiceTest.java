package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import net.stoerr.minichatgpt.ai.SearchAgentClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ToolExecutionServiceTest {

    @Mock
    private DocumentSearchService documentSearchService;

    @Mock
    private ConversationService conversationService;

    @Mock
    private SearchAgentClient searchAgentClient;

    @Test
    void currentDateTimeToolReturnsIsoTimestamp() {
        String result = new ToolExecutionService.CurrentDateTimeTools().current_datetime();

        assertThat(result).matches("\\d{4}-\\d{2}-\\d{2}T.*");
    }

    @Test
    void documentSearchToolTrimsQueryAndClampsTopK() {
        DocumentSearchResponse response = new DocumentSearchResponse(List.of(
                new DocumentSearchResult("doc-1", "Doc", "Heading", 0.75, "summary", "content", "2026-01-01T00:00:00Z")
        ));
        when(documentSearchService.searchProject("project-1", "query", 10)).thenReturn(response);

        String json = new ToolExecutionService.DocumentSearchTools(documentSearchService, "project-1")
                .search_documentstore("  query  ", 99);

        assertThat(json).contains("\"doc-1\"").contains("\"score\":0.75");
        verify(documentSearchService).searchProject("project-1", "query", 10);
    }

    @Test
    void canvasToolUpdatesConversationAndRecordsAssistantAsUpdater() {
        ToolExecutionService.CanvasUpdateState state = new ToolExecutionService.CanvasUpdateState();

        String result = new ToolExecutionService.CanvasTools(conversationService, "conversation-1", state)
                .update_canvas("  # Title  ", " refined ");

        verify(conversationService).updateCanvas("conversation-1", "# Title", "assistant");
        assertThat(state.getUpdatedBy()).isEqualTo("assistant");
        assertThat(result).isEqualTo("{\"status\":\"ok\",\"summary\":\"refined\"}");
    }

    @Test
    void searchAgentToolTrimsTaskAppendsRunAndReturnsAnswer() {
        List<SearchToolRun> runs = new ArrayList<>();
        when(searchAgentClient.search("latest facts")).thenReturn("result text");

        String result = new ToolExecutionService.SearchAgentTools(searchAgentClient, runs)
                .ask_search_agent("  latest facts ");

        assertThat(result).isEqualTo("result text");
        assertThat(runs).containsExactly(new SearchToolRun("latest facts", "result text"));
        verify(searchAgentClient).search("latest facts");
    }
}
