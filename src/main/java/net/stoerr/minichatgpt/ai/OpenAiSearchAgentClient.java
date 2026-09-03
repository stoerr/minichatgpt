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
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null
        );
        String logKey = "search-agent-" + LOG_SEQUENCE.incrementAndGet();
        modelLoggingService.write(logKey + "-request.json", JsonSupport.write(Map.of(
                "model", model,
                "task", normalized,
                "request", request
        )));
        try {
            OpenAiApi.ChatCompletion response = openAiApi.chatCompletionEntity(request).getBody();
            modelLoggingService.write(logKey + "-response.json", JsonSupport.write(response));
            if (response == null || response.choices() == null || response.choices().isEmpty()) {
                return "";
            }
            OpenAiApi.ChatCompletionMessage message = response.choices().get(0).message();
            return message == null || message.content() == null ? "" : message.content().trim();
        } catch (RuntimeException exception) {
            modelLoggingService.write(logKey + "-error.json", JsonSupport.write(Map.of(
                    "model", model,
                    "task", normalized,
                    "errorType", exception.getClass().getName(),
                    "message", String.valueOf(exception.getMessage())
            )));
            throw exception;
        }
    }
}
