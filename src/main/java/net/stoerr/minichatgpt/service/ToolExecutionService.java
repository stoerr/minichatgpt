package net.stoerr.minichatgpt.service;

import java.util.ArrayList;
import java.util.List;
import net.stoerr.minichatgpt.ai.SearchAgentClient;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MemoryEntity;
import net.stoerr.minichatgpt.model.MemoryScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

/**
 * Registers the application tools exposed to the chat model.
 */
@Service
public class ToolExecutionService {

    private static final Logger log = LoggerFactory.getLogger(ToolExecutionService.class);

    public ToolContext createToolContext() {
        return new ToolContext(new ArrayList<>(), new ArrayList<>());
    }

    public void registerCurrentDatetime(ToolContext context) {
        context.toolObjects().add(new CurrentDateTimeTools());
        context.instructions().add("current_datetime(): fetch the current date and time in ISO 8601 format (system timezone).");
    }

    public void registerDocumentSearch(ToolContext context, DocumentSearchService searchService, String projectId) {
        context.toolObjects().add(new DocumentSearchTools(searchService, projectId));
        context.instructions().add("search_documentstore(query, top_k?): retrieve supporting evidence from the project's uploaded documents before answering questions that refer to them.");
    }

    public void registerCanvasUpdate(ToolContext context, ConversationService conversationService, String conversationId, CanvasUpdateState state) {
        context.toolObjects().add(new CanvasTools(conversationService, conversationId, state));
        context.instructions().add("update_canvas(markdown, summary?): update the shared markdown canvas if the user asks you to edit or restructure it.");
    }

    public void registerSearchAgent(ToolContext context, SearchAgentClient searchAgentClient, List<SearchToolRun> searchRuns) {
        context.toolObjects().add(new SearchAgentTools(searchAgentClient, searchRuns));
        context.instructions().add("ask_search_agent(search_task): run a live web search. The search_task should be a clear instruction for the subagent, specifying the topic, required data points, constraints, and preferred source types.");
    }

    public void registerMemoryTools(ToolContext context, MemoryService memoryService, ConversationEntity conversation) {
        if (conversation.getMemoryScope() != null && conversation.getMemoryScope() != MemoryScope.NONE) {
            context.toolObjects().add(new MemorySearchTools(memoryService, conversation));
            context.instructions().add("search_memory(query, top_k?): retrieve relevant remembered facts from the currently selected memory scope before answering personalized questions.");
        }
        if (conversation.isMemoryWriteEnabled()) {
            context.toolObjects().add(new MemoryWriteTools(memoryService, conversation));
            context.instructions().add("save_memory(content, summary?): persist a stable fact or preference in the selected memory scope.");
        }
    }

    public record ToolContext(List<Object> toolObjects, List<String> instructions) { }

    public static class CanvasUpdateState {
        private String updatedBy;

        public String getUpdatedBy() {
            return updatedBy;
        }
    }

    static class CurrentDateTimeTools {

        @Tool(name = "current_datetime", description = "Return the current date and time in ISO 8601 format using the system timezone.")
        public String current_datetime() {
            return Support.currentDateTimeString();
        }
    }

    static class DocumentSearchTools {
        private final DocumentSearchService searchService;
        private final String projectId;

        DocumentSearchTools(DocumentSearchService searchService, String projectId) {
            this.searchService = searchService;
            this.projectId = projectId;
        }

        @Tool(name = "search_documentstore", description = "Search the project document store for background knowledge and return JSON results.")
        public String search_documentstore(
                @ToolParam(description = "Natural language description of what information to retrieve from the project documents.") String query,
                @ToolParam(description = "Number of matches to retrieve, between 1 and 10.") Integer topK
        ) {
            int clampedTopK = topK == null ? 5 : Math.max(1, Math.min(10, topK));
            return JsonSupport.write(searchService.searchProject(projectId, query == null ? "" : query.trim(), clampedTopK));
        }
    }

    static class CanvasTools {
        private final ConversationService conversationService;
        private final String conversationId;
        private final CanvasUpdateState state;

        CanvasTools(ConversationService conversationService, String conversationId, CanvasUpdateState state) {
            this.conversationService = conversationService;
            this.conversationId = conversationId;
            this.state = state;
        }

        @Tool(name = "update_canvas", description = "Update the shared markdown canvas for this conversation.")
        public String update_canvas(
                @ToolParam(description = "The full updated markdown content for the canvas.") String markdown,
                @ToolParam(description = "Optional short summary of what changed.") String summary
        ) {
            conversationService.updateCanvas(conversationId, markdown == null ? "" : markdown.strip(), "assistant");
            state.updatedBy = "assistant";
            if (summary == null || summary.isBlank()) {
                return "{\"status\":\"ok\"}";
            }
            return "{\"status\":\"ok\",\"summary\":" + JsonSupport.quote(summary.strip()) + "}";
        }
    }

    static class SearchAgentTools {
        private final SearchAgentClient searchAgentClient;
        private final List<SearchToolRun> searchRuns;

        SearchAgentTools(SearchAgentClient searchAgentClient, List<SearchToolRun> searchRuns) {
            this.searchAgentClient = searchAgentClient;
            this.searchRuns = searchRuns;
        }

        @Tool(name = "ask_search_agent", description = "Run a live web search for current information and return the answer.")
        public String ask_search_agent(
                @ToolParam(description = "Detailed task and constraints for the search agent.") String searchTask
        ) {
            String task = searchTask == null ? "" : searchTask.trim();
            String answer = searchAgentClient.search(task);
            searchRuns.add(new SearchToolRun(task, answer));
            return answer;
        }
    }

    static class MemorySearchTools {
        private final MemoryService memoryService;
        private final ConversationEntity conversation;

        MemorySearchTools(MemoryService memoryService, ConversationEntity conversation) {
            this.memoryService = memoryService;
            this.conversation = conversation;
        }

        @Tool(name = "search_memory", description = "Search the selected persistent memory scope and return JSON results.")
        public String search_memory(
                @ToolParam(description = "Natural language description of which remembered facts to retrieve.") String query,
                @ToolParam(description = "Number of matches to retrieve, between 1 and 10.") Integer topK
        ) {
            try {
                return JsonSupport.write(memoryService.search(conversation, query == null ? "" : query.trim(), topK));
            } catch (Exception e) {
                log.warn("search_memory failed: {}", e.getMessage());
                return "{\"status\":\"error\",\"message\":" + JsonSupport.quote(e.getMessage()) + "}";
            }
        }
    }

    static class MemoryWriteTools {
        private final MemoryService memoryService;
        private final ConversationEntity conversation;

        MemoryWriteTools(MemoryService memoryService, ConversationEntity conversation) {
            this.memoryService = memoryService;
            this.conversation = conversation;
        }

        @Tool(name = "save_memory", description = "Persist a stable fact or preference in the selected memory scope.")
        public String save_memory(
                @ToolParam(description = "The stable fact, preference, or decision to remember.") String content,
                @ToolParam(description = "Optional short summary for retrieval.") String summary
        ) {
            try {
                MemoryEntity saved = memoryService.save(conversation, content, summary);
                return "{\"status\":\"ok\",\"memory_id\":" + JsonSupport.quote(saved.getId()) + "}";
            } catch (Exception e) {
                log.warn("save_memory failed: {}", e.getMessage());
                return "{\"status\":\"error\",\"message\":" + JsonSupport.quote(e.getMessage()) + "}";
            }
        }
    }
}
