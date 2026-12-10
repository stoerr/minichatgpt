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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import net.stoerr.minichatgpt.dto.TokenUsage;
import net.stoerr.minichatgpt.service.ModelLoggingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    /** Assistant message property holding the JSON array of replayable Responses output items (reasoning state). */
    public static final String REPLAY_OUTPUT_ITEMS = "responses_output_items";
    private static final Logger LOG = LoggerFactory.getLogger(OpenAiResponsesChatClient.class);
    /** Tools that are read-only and safe to run concurrently with their siblings within a single round. */
    private static final java.util.Set<String> PARALLEL_SAFE_TOOLS = java.util.Set.of(
            "ask_search_agent", "search_documentstore", "search_memory", "current_datetime");
    /** OpenAI-hosted sandboxed Python execution; the model writes and runs code itself. */
    static final ProgrammaticToolCallingTool PROGRAMMATIC_TOOL_CALLING = new ProgrammaticToolCallingTool("programmatic_tool_calling");
    private static final List<String> DIRECT_AND_PROGRAMMATIC = List.of("direct", "programmatic");
    static final HostedShellTool HOSTED_SHELL = new HostedShellTool("shell", new ShellEnvironment("container_auto"));
    static final CodeInterpreterTool CODE_INTERPRETER = new CodeInterpreterTool("code_interpreter",
            new CodeInterpreterContainer("auto"));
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
        List<Object> tools = new ArrayList<>();
        if (toolObjects != null && !toolObjects.isEmpty()) {
            for (ToolCallback callback : ToolCallbacks.from(toolObjects.toArray())) {
                var definition = callback.getToolDefinition();
                if (callbacks.putIfAbsent(definition.name(), callback) != null) {
                    throw new IllegalArgumentException("Duplicate tool: " + definition.name());
                }
                try {
                    tools.add(new FunctionTool("function", definition.name(), definition.description(),
                            mapper.readTree(definition.inputSchema()), false, DIRECT_AND_PROGRAMMATIC));
                } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
                    throw new IllegalArgumentException("Invalid schema for tool " + definition.name(), exception);
                }
            }
        }
        tools.add(CODE_INTERPRETER);
        tools.add(HOSTED_SHELL);
        if (!callbacks.isEmpty()) {
            tools.add(0, PROGRAMMATIC_TOOL_CALLING);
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
            List<JsonNode> roundItems = new ArrayList<>();
            StringBuilder answer = new StringBuilder();
            boolean programRan = false;
            for (JsonNode item : output) {
                // Preserve all output items, including opaque/encrypted reasoning, for the next tool round.
                input.add(item);
                roundItems.add(item);
                switch (item.path("type").asText()) {
                    case "function_call" -> calls.add(item);
                    case "program", "program_output" -> programRan = true;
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
                if (!answer.isEmpty()) {
                    // Reasoning items must be replayed together with the message they belong to, so keep the final round.
                    List<JsonNode> replay = roundItems.stream().anyMatch(item -> "reasoning".equals(item.path("type").asText()))
                            ? roundItems : List.of();
                    return new GenerationResult(answer.toString(), TokenUsage.fromResponsesUsage(response.path("usage")), replay);
                }
                // Programmatic tool calls ran server-side without a client-visible function call; let the model continue.
                if (!programRan) {
                    throw new IllegalStateException("OpenAI Responses returned neither text nor function calls");
                }
                continue;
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
            // Within a single round the model emits all function calls atomically on the same conversation state, so
            // they are independent by construction. Read-only tools (web search, document/memory search, datetime) are
            // executed in parallel; state-changing tools (update_canvas, save_memory) stay serial so their shared
            // writes never interleave. Results are re-ordered back into the original call order so the input sequence
            // and the tool-run list stay deterministic.
            java.util.List<JsonNode> parallelCalls = calls.stream()
                    .filter(call -> PARALLEL_SAFE_TOOLS.contains(call.path("name").asText())).toList();
            java.util.Map<String, String> results = new ConcurrentHashMap<>();
            if (!parallelCalls.isEmpty()) {
                ExecutorService executor = Executors.newFixedThreadPool(
                        Math.min(parallelCalls.size(), Runtime.getRuntime().availableProcessors()));
                try {
                    java.util.List<Future<?>> futures = new ArrayList<>();
                    for (JsonNode call : parallelCalls) {
                        ToolCallback callback = callbacks.get(call.path("name").asText());
                        futures.add(executor.submit(() ->
                                results.put(call.path("call_id").asText(),
                                        callback.call(call.path("arguments").asText()))));
                    }
                    for (Future<?> future : futures) {
                        try {
                            future.get();
                        } catch (InterruptedException | ExecutionException exception) {
                            if (exception instanceof InterruptedException) {
                                Thread.currentThread().interrupt();
                            }
                            throw new IllegalStateException("Tool call failed", exception);
                        }
                    }
                } finally {
                    executor.shutdownNow();
                }
            }
            for (JsonNode call : calls) {
                boolean parallel = PARALLEL_SAFE_TOOLS.contains(call.path("name").asText());
                String result = parallel ? results.get(call.path("call_id").asText())
                        : callbacks.get(call.path("name").asText()).call(call.path("arguments").asText());
                // Echo the caller unchanged so the service resumes the program that issued a programmatic call.
                JsonNode caller = call.path("caller");
                input.add(mapper.valueToTree(new FunctionOutput("function_call_output",
                        call.path("call_id").asText(), result == null ? "" : result, caller.isMissingNode() ? null : caller)));
            }
        }
        throw new IllegalStateException("Unreachable tool loop state");
    }

    private List<JsonNode> promptInput(Prompt prompt) {
        List<JsonNode> input = new ArrayList<>();
        for (var message : prompt.getInstructions()) {
            if (message instanceof ToolResponseMessage toolMessage) {
                for (var response : toolMessage.getResponses()) {
                    input.add(mapper.valueToTree(new FunctionOutput("function_call_output", response.id(), response.responseData(), null)));
                }
            } else {
                List<JsonNode> replay = message instanceof AssistantMessage assistant ? replayItems(assistant) : List.of();
                if (!replay.isEmpty()) {
                    input.addAll(replay);
                } else if (StringUtils.hasText(message.getText())) {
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

    /** Stored output items of an earlier assistant turn; empty when none were kept or they cannot be read. */
    private List<JsonNode> replayItems(AssistantMessage assistant) {
        Object stored = assistant.getMetadata().get(REPLAY_OUTPUT_ITEMS);
        if (!(stored instanceof String json) || !StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            List<JsonNode> items = new ArrayList<>();
            mapper.readTree(json).forEach(items::add);
            return items;
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            LOG.error("Ignoring unreadable stored reasoning items", exception);
            return List.of();
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ResponseRequest(String model, List<JsonNode> input, List<Object> tools,
            Reasoning reasoning, boolean store, List<String> include) { }
    record Reasoning(String effort) { }
    record CodeInterpreterTool(String type, CodeInterpreterContainer container) { }
    record CodeInterpreterContainer(String type) { }
    record HostedShellTool(String type, ShellEnvironment environment) { }
    record ShellEnvironment(String type) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record FunctionTool(String type, String name, String description, JsonNode parameters, boolean strict,
            @JsonProperty("allowed_callers") List<String> allowedCallers) { }
    record ProgrammaticToolCallingTool(String type) { }
    record InputMessage(String role, String content) { }
    record FunctionCall(String type, @JsonProperty("call_id") String callId, String name, String arguments) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record FunctionOutput(String type, @JsonProperty("call_id") String callId, String output, JsonNode caller) { }
}
