package net.stoerr.minichatgpt.ai;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import net.stoerr.minichatgpt.service.JsonSupport;
import net.stoerr.minichatgpt.service.ModelLoggingService;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.util.StringUtils;

/**
 * OpenAI-backed search subagent client for live web research.
 */
public class OpenAiSearchAgentClient implements SearchAgentClient {

    private static final String SYSTEM_PROMPT = """
            You are a focused web-search subagent.
            When given a search task, run a short, targeted web investigation and return concise, factual answers with explicit source attributions when possible.
            Output should be markdown.
            Prefer official documentation and reputable sources; if the required data is not findable, say so clearly and do not invent facts.
            When the task asks for data points, return them in a compact list.
            """;
    private static final AtomicLong LOG_SEQUENCE = new AtomicLong();

    private final OpenAiApi openAiApi;
    private final String model;
    private final ModelLoggingService modelLoggingService;

    public OpenAiSearchAgentClient(OpenAiApi openAiApi, String model, ModelLoggingService modelLoggingService) {
        this.openAiApi = openAiApi;
        this.model = model;
        this.modelLoggingService = modelLoggingService;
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
        OpenAiApi.ChatCompletionRequest request = new OpenAiApi.ChatCompletionRequest(
                List.of(
                        new OpenAiApi.ChatCompletionMessage(SYSTEM_PROMPT, OpenAiApi.ChatCompletionMessage.Role.SYSTEM),
                        new OpenAiApi.ChatCompletionMessage(normalized, OpenAiApi.ChatCompletionMessage.Role.USER)
                ),
                model,
                null
        );
        String logKey = "search-agent-" + LOG_SEQUENCE.incrementAndGet();
        String requestJson = JsonSupport.write(Map.of(
                "model", model,
                "task", normalized,
                "request", request
        ));
        modelLoggingService.write(logKey + "-request.json", requestJson);
        modelLoggingService.logJson(ModelLoggingService.Type.SEARCH, JsonSupport.write(Map.of(
                "type", "search",
                "direction", "request",
                "model", model,
                "task", normalized
        )));
        try {
            org.springframework.http.ResponseEntity<OpenAiApi.ChatCompletion> responseEntity =
                    openAiApi.chatCompletionEntity(request);
            int status = responseEntity == null ? 0 : responseEntity.getStatusCodeValue();
            modelLoggingService.write(logKey + "-response.json", JsonSupport.write(responseEntity == null ? null : responseEntity.getBody()));
            modelLoggingService.logJson(ModelLoggingService.Type.SEARCH, JsonSupport.write(Map.of(
                    "type", "search",
                    "direction", "response",
                    "model", model,
                    "task", normalized,
                    "status", status
            )));
            OpenAiApi.ChatCompletion response = responseEntity == null ? null : responseEntity.getBody();
            if (response == null || response.choices() == null || response.choices().isEmpty()) {
                return "";
            }
            OpenAiApi.ChatCompletionMessage message = response.choices().get(0).message();
            return message == null || message.content() == null ? "" : message.content().trim();
        } catch (RuntimeException exception) {
            String errorJson = JsonSupport.write(Map.of(
                    "model", model,
                    "task", normalized,
                    "errorType", exception.getClass().getName(),
                    "message", String.valueOf(exception.getMessage())
            ));
            modelLoggingService.write(logKey + "-error.json", errorJson);
            modelLoggingService.logJson(ModelLoggingService.Type.SEARCH, JsonSupport.write(Map.of(
                    "type", "search",
                    "direction", "error",
                    "model", model,
                    "task", normalized,
                    "error", exception.getClass().getName(),
                    "message", String.valueOf(exception.getMessage())
            )));
            throw exception;
        }
    }
}
