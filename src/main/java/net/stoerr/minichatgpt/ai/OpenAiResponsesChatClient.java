package net.stoerr.minichatgpt.ai;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.stoerr.minichatgpt.dto.TokenUsage;
import net.stoerr.minichatgpt.service.ModelLoggingService;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/** Responses API bridge retaining Spring AI's annotated application tools. */
public class OpenAiResponsesChatClient implements ChatClientFacade {

    private static final int MAX_TOOL_ROUNDS = 16;
    private final RestClient client;
    private final ObjectMapper mapper;
    private final ModelLoggingService logging;
    private final String model;
    private final Reasoning reasoning;

    public OpenAiResponsesChatClient(RestClient client, ObjectMapper mapper, ModelLoggingService logging,
            String model, String reasoningEffort) {
        this.client = client;
        this.mapper = mapper;
        this.logging = logging;
        this.model = model;
        this.reasoning = StringUtils.hasText(reasoningEffort) ? new Reasoning(reasoningEffort.trim()) : null;
    }

    @Override
    public GenerationResult generateReply(Prompt prompt, List<Object> toolObjects) {
        Map<String, ToolCallback> callbacks = new LinkedHashMap<>();
        List<FunctionTool> tools = new ArrayList<>();
        if (toolObjects != null && !toolObjects.isEmpty()) {
            for (ToolCallback callback : ToolCallbacks.from(toolObjects.toArray())) {
                var definition = callback.getToolDefinition();
                if (callbacks.putIfAbsent(definition.name(), callback) != null) {
                    throw new IllegalArgumentException("Duplicate tool: " + definition.name());
                }
                try {
                    tools.add(new FunctionTool("function", definition.name(), definition.description(),
                            mapper.readTree(definition.inputSchema()), false));
                } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
                    throw new IllegalArgumentException("Invalid schema for tool " + definition.name(), exception);
                }
            }
        }
        List<JsonNode> input = promptInput(prompt);
        String logKey = "responses-" + UUID.randomUUID();
        for (int round = 0; round <= MAX_TOOL_ROUNDS; round++) {
            var request = new ResponseRequest(model, input, tools, reasoning, false,
                    List.of("reasoning.encrypted_content"));
            logging.write(logKey + "-" + round + "-request.json", mapper.valueToTree(request).toString());
            JsonNode response = client.post().uri("/v1/responses").contentType(MediaType.APPLICATION_JSON)
                    .body(request).retrieve().body(JsonNode.class);
            logging.write(logKey + "-" + round + "-response.json", String.valueOf(response));
            if (response == null || !"completed".equals(response.path("status").asText())) {
                throw new IllegalStateException("OpenAI Responses did not complete (status: "
                        + (response == null ? "empty response" : response.path("status").asText("missing")) + ")");
            }
            JsonNode output = response.path("output");
            if (!output.isArray()) {
                throw new IllegalStateException("OpenAI Responses returned no output array");
            }
            List<JsonNode> calls = new ArrayList<>();
            StringBuilder answer = new StringBuilder();
            for (JsonNode item : output) {
                // Preserve all output items, including opaque/encrypted reasoning, for the next tool round.
                input.add(item);
                switch (item.path("type").asText()) {
                    case "function_call" -> calls.add(item);
                    case "message" -> {
                        for (JsonNode content : item.path("content")) {
                            if ("output_text".equals(content.path("type").asText())) {
                                answer.append(content.path("text").asText());
                            } else if ("refusal".equals(content.path("type").asText())) {
                                answer.append(content.path("refusal").asText());
                            }
                        }
                    }
                    default -> { }
                }
            }
            if (calls.isEmpty()) {
                if (answer.isEmpty()) {
                    throw new IllegalStateException("OpenAI Responses returned neither text nor function calls");
                }
                return new GenerationResult(answer.toString(), TokenUsage.fromResponsesUsage(response.path("usage")));
            }
            if (round == MAX_TOOL_ROUNDS) {
                throw new IllegalStateException("OpenAI Responses exceeded " + MAX_TOOL_ROUNDS + " tool rounds");
            }
            // Validate the entire batch before executing any potentially state-changing tool.
            for (JsonNode call : calls) {
                if (!callbacks.containsKey(call.path("name").asText())
                        || !StringUtils.hasText(call.path("call_id").asText())
                        || !call.path("arguments").isTextual()) {
                    throw new IllegalStateException("OpenAI Responses returned an unknown or malformed function call");
                }
            }
            for (JsonNode call : calls) {
                String result = callbacks.get(call.path("name").asText()).call(call.path("arguments").asText());
                input.add(mapper.valueToTree(new FunctionOutput("function_call_output",
                        call.path("call_id").asText(), result == null ? "" : result)));
            }
        }
        throw new IllegalStateException("Unreachable tool loop state");
    }

    private List<JsonNode> promptInput(Prompt prompt) {
        List<JsonNode> input = new ArrayList<>();
        for (var message : prompt.getInstructions()) {
            if (message instanceof ToolResponseMessage toolMessage) {
                for (var response : toolMessage.getResponses()) {
                    input.add(mapper.valueToTree(new FunctionOutput("function_call_output", response.id(), response.responseData())));
                }
            } else {
                if (StringUtils.hasText(message.getText())) {
                    input.add(mapper.valueToTree(new InputMessage(message.getMessageType().getValue(), message.getText())));
                }
                if (message instanceof AssistantMessage assistant) {
                    for (var call : assistant.getToolCalls()) {
                        input.add(mapper.valueToTree(new FunctionCall("function_call", call.id(), call.name(), call.arguments())));
                    }
                }
            }
        }
        return input;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ResponseRequest(String model, List<JsonNode> input, List<FunctionTool> tools,
            Reasoning reasoning, boolean store, List<String> include) { }
    record Reasoning(String effort) { }
    record FunctionTool(String type, String name, String description, JsonNode parameters, boolean strict) { }
    record InputMessage(String role, String content) { }
    record FunctionCall(String type, @JsonProperty("call_id") String callId, String name, String arguments) { }
    record FunctionOutput(String type, @JsonProperty("call_id") String callId, String output) { }
}
