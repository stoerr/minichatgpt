package net.stoerr.minichatgpt.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import org.springframework.stereotype.Service;

@Service
public class ToolExecutionService {

    public ToolContext createToolContext() {
        return new ToolContext(new ArrayList<>(), new LinkedHashMap<>(), new ArrayList<>());
    }

    public void registerCurrentDatetime(ToolContext context) {
        context.tools().add(Map.of(
                "type", "function",
                "function", Map.of(
                        "name", "current_datetime",
                        "description", "Return the current date and time in ISO 8601 format (system timezone).",
                        "parameters", Map.of("type", "object", "properties", Map.of(), "additionalProperties", false)
                )
        ));
        context.handlers().put("current_datetime", arguments -> Support.currentDateTimeString());
        context.instructions().add("current_datetime(): fetch the current date and time in ISO 8601 format (system timezone).");
    }

    public void registerDocumentSearch(ToolContext context, DocumentSearchService searchService, String projectId) {
        context.tools().add(Map.of(
                "type", "function",
                "function", Map.of(
                        "name", "search_documentstore",
                        "description", "Search the project document store for background knowledge and include the results in your reply.",
                        "parameters", Map.of("type", "object", "properties", Map.of("query", Map.of("type", "string"), "top_k", Map.of("type", "integer")), "required", List.of("query"), "additionalProperties", false)
                )
        ));
        context.handlers().put("search_documentstore", arguments -> {
            String query = String.valueOf(arguments.getOrDefault("query", "")).trim();
            int topK = arguments.get("top_k") instanceof Number number ? number.intValue() : 5;
            return JsonSupport.write(searchService.searchProject(projectId, query, Math.max(1, Math.min(10, topK))));
        });
        context.instructions().add("search_documentstore(query, top_k?): retrieve supporting evidence from the project's uploaded documents before answering questions that refer to them.");
    }

    public void registerCanvasUpdate(ToolContext context, ConversationService conversationService, String conversationId, CanvasUpdateState state) {
        context.tools().add(Map.of(
                "type", "function",
                "function", Map.of(
                        "name", "update_canvas",
                        "description", "Update the shared markdown canvas for this conversation.",
                        "parameters", Map.of("type", "object", "properties", Map.of("markdown", Map.of("type", "string"), "summary", Map.of("type", "string")), "required", List.of("markdown"), "additionalProperties", false)
                )
        ));
        context.handlers().put("update_canvas", arguments -> {
            String markdown = String.valueOf(arguments.getOrDefault("markdown", "")).strip();
            String summary = String.valueOf(arguments.getOrDefault("summary", "")).strip();
            conversationService.updateCanvas(conversationId, markdown, "assistant");
            state.updatedBy = "assistant";
            return summary.isBlank() ? "{\"status\":\"ok\"}" : "{\"status\":\"ok\",\"summary\":" + JsonSupport.quote(summary) + "}";
        });
        context.instructions().add("update_canvas(markdown, summary?): update the shared markdown canvas if the user asks you to edit or restructure it.");
    }

    public void registerSearchAgent(ToolContext context, SearchAgentService searchAgentService, List<Map<String, String>> searchRuns) {
        context.tools().add(Map.of(
                "type", "function",
                "function", Map.of(
                        "name", "ask_search_agent",
                        "description", "Use when you need current information from the web.",
                        "parameters", Map.of("type", "object", "properties", Map.of("search_task", Map.of("type", "string")), "required", List.of("search_task"), "additionalProperties", false)
                )
        ));
        context.handlers().put("ask_search_agent", arguments -> {
            String task = String.valueOf(arguments.getOrDefault("search_task", "")).trim();
            String answer = searchAgentService.search(task);
            searchRuns.add(Map.of("search_task", task, "answer", answer));
            return answer;
        });
        context.instructions().add("ask_search_agent(search_task): run a live web search. The search_task should be a clear instruction for the subagent, specifying the topic, required data points, constraints, and preferred source types.");
    }

    public BiFunction<String, Map<String, Object>, String> executor(ToolContext context) {
        return (name, arguments) -> {
            ToolHandler handler = context.handlers().get(name);
            if (handler == null) {
                return "{\"error\":\"Unknown tool\"}";
            }
            return handler.execute(arguments);
        };
    }

    public record ToolContext(
            List<Map<String, Object>> tools,
            Map<String, ToolHandler> handlers,
            List<String> instructions
    ) { }

    public interface ToolHandler {
        String execute(Map<String, Object> arguments);
    }

    public static class CanvasUpdateState {
        private String updatedBy;

        public String getUpdatedBy() {
            return updatedBy;
        }
    }
}
