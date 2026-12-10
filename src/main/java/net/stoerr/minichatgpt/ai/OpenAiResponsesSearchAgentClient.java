package net.stoerr.minichatgpt.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import net.stoerr.minichatgpt.service.ModelLoggingService;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * Search subagent on the OpenAI Responses API with the hosted {@code web_search} tool.
 */
public class OpenAiResponsesSearchAgentClient implements SearchAgentClient {

    private static final String INSTRUCTIONS = """
            You are a focused web-search subagent.
            When given a search task, run a short, targeted web investigation and return concise, factual answers with explicit source attributions when possible.
            Output should be markdown.
            Prefer official documentation and reputable sources; if the required data is not findable, say so clearly and do not invent facts.
            When the task asks for data points, return them in a compact list.
            Use the code interpreter to compute, convert, or aggregate numbers found during the search instead of estimating them.
            """;
    private static final AtomicLong LOG_SEQUENCE = new AtomicLong();

    private final RestClient client;
    private final ObjectMapper mapper;
    private final String model;
    private final ModelLoggingService logging;

    public OpenAiResponsesSearchAgentClient(RestClient client, ObjectMapper mapper, ModelLoggingService logging, String model) {
        this.client = client;
        this.mapper = mapper;
        this.logging = logging;
        this.model = model;
    }

    @Override
    public boolean isConfigured() {
        return StringUtils.hasText(model);
    }

    @Override
    public String search(String task) {
        String normalized = task == null ? "" : task.trim();
        if (normalized.isEmpty()) {
            return "";
        }
        var request = new SearchRequest(model, INSTRUCTIONS, normalized, List.of(new WebSearchTool("web_search"), OpenAiResponsesChatClient.CODE_INTERPRETER, OpenAiResponsesChatClient.HOSTED_SHELL), false);
        String logKey = "search-agent-" + LOG_SEQUENCE.incrementAndGet();
        logging.write(logKey + "-request.json", mapper.valueToTree(request).toString());
        logging.logJson(ModelLoggingService.Type.SEARCH, mapper.valueToTree(new SearchLog(model, normalized, "request", null, null)).toString());
        try {
            JsonNode response = client.post().uri("/v1/responses").contentType(MediaType.APPLICATION_JSON)
                    .body(request).retrieve().body(JsonNode.class);
            String status = response == null ? "empty response" : response.path("status").asText("missing");
            logging.write(logKey + "-response.json", String.valueOf(response));
            logging.logJson(ModelLoggingService.Type.SEARCH, mapper.valueToTree(new SearchLog(model, normalized, "response", status, null)).toString());
            if (response == null || !"completed".equals(status)) {
                throw new IllegalStateException("OpenAI search agent did not complete (status: " + status + ")");
            }
            return outputText(response);
        } catch (RuntimeException exception) {
            logging.write(logKey + "-error.json", mapper.valueToTree(new SearchError(model, normalized,
                    exception.getClass().getName(), String.valueOf(exception.getMessage()))).toString());
            logging.logJson(ModelLoggingService.Type.SEARCH, mapper.valueToTree(new SearchLog(model, normalized, "error",
                    null, exception.getClass().getName())).toString());
            throw exception;
        }
    }

    /** Concatenates the output_text parts of all assistant message items; web_search_call items are skipped. */
    private static String outputText(JsonNode response) {
        StringBuilder text = new StringBuilder();
        for (JsonNode item : response.path("output")) {
            if ("message".equals(item.path("type").asText())) {
                for (JsonNode content : item.path("content")) {
                    if ("output_text".equals(content.path("type").asText())) {
                        text.append(content.path("text").asText());
                    } else if ("refusal".equals(content.path("type").asText())) {
                        text.append(content.path("refusal").asText());
                    }
                }
            }
        }
        return text.toString().trim();
    }

    record SearchRequest(String model, String instructions, String input, List<Object> tools, boolean store) { }
    record WebSearchTool(String type) { }
    record SearchLog(String model, String task, String direction, String status, String error) { }
    record SearchError(String model, String task, String errorType, String message) { }
}
