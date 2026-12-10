package net.stoerr.minichatgpt.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import net.stoerr.minichatgpt.service.JsonSupport;
import net.stoerr.minichatgpt.service.ModelLoggingService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

class OpenAiResponsesChatClientTest {
    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://example.test")
            .defaultHeaders(headers -> headers.setBearerAuth("test-key"));
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final CounterTool tool = new CounterTool();

    private OpenAiResponsesChatClient client(String effort) {
        return new OpenAiResponsesChatClient(builder.build(), JsonSupport.mapper(),
                new ModelLoggingService(new MiniChatGptProperties()), "gpt-6-astra", effort);
    }

    @Test
    void executesMultipleToolRoundsAndPreservesReasoningAndCallIds() {
        var client = client("high");
        server.expect(requestTo("https://example.test/v1/responses"))
                .andExpect(method(HttpMethod.POST)).andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(jsonPath("$.model").value("gpt-6-astra"))
                .andExpect(jsonPath("$.reasoning.effort").value("high"))
                .andExpect(jsonPath("$.reasoning_effort").doesNotExist())
                .andExpect(jsonPath("$.store").value(false))
                .andExpect(jsonPath("$.include[0]").value("reasoning.encrypted_content"))
                .andExpect(jsonPath("$.input[0].role").value("system"))
                .andExpect(jsonPath("$.input[1].role").value("user"))
                .andExpect(jsonPath("$.tools[0].type").value("programmatic_tool_calling"))
                .andExpect(jsonPath("$.tools[1].name").value("count"))
                .andExpect(jsonPath("$.tools[1].strict").value(false))
                .andExpect(jsonPath("$.tools[1].allowed_callers[1]").value("programmatic"))
                .andExpect(jsonPath("$.tools[1].parameters.type").value("object"))
                .andRespond(withSuccess("""
                        {"status":"completed","output":[
                          {"type":"reasoning","id":"rs_1","summary":[],"encrypted_content":"opaque"},
                          {"type":"function_call","call_id":"call_1","name":"count","arguments":"{\\"n\\":1}"},
                          {"type":"function_call","call_id":"call_2","name":"count","arguments":"{\\"n\\":2}"}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://example.test/v1/responses"))
                .andExpect(jsonPath("$.input[2].encrypted_content").value("opaque"))
                .andExpect(jsonPath("$.input[5].call_id").value("call_1"))
                .andExpect(jsonPath("$.input[5].output").value("1"))
                .andExpect(jsonPath("$.input[6].call_id").value("call_2"))
                .andExpect(jsonPath("$.input[6].output").value("2"))
                .andRespond(withSuccess(callResponse("call_3"), MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://example.test/v1/responses"))
                .andExpect(jsonPath("$.input[2].encrypted_content").value("opaque"))
                .andExpect(jsonPath("$.input[8].call_id").value("call_3"))
                .andExpect(jsonPath("$.input[8].output").value("3"))
                .andRespond(withSuccess(answerResponse(), MediaType.APPLICATION_JSON));

        assertThat(client.generateReply(new Prompt(List.of(new SystemMessage("Use tools"), new UserMessage("Count"))),
                List.of(tool)).text()).isEqualTo("All done.");
        assertThat(tool.calls).isEqualTo(3);
        server.verify();
    }

    @Test
    void translatesHistoricalToolMessagesAndOmitsUnsetEffort() {
        var client = client("");
        server.expect(requestTo("https://example.test/v1/responses"))
                .andExpect(jsonPath("$.reasoning").doesNotExist())
                .andExpect(jsonPath("$.input[0].role").value("assistant"))
                .andExpect(jsonPath("$.input[1].type").value("function_call"))
                .andExpect(jsonPath("$.input[1].call_id").value("old_call"))
                .andExpect(jsonPath("$.input[2].type").value("function_call_output"))
                .andExpect(jsonPath("$.input[2].output").value("old result"))
                .andRespond(withSuccess(answerResponse(), MediaType.APPLICATION_JSON));
        var assistant = AssistantMessage.builder().content("Checking")
                .toolCalls(List.of(new AssistantMessage.ToolCall("old_call", "function", "count", "{}"))).build();
        var result = ToolResponseMessage.builder()
                .responses(List.of(new ToolResponseMessage.ToolResponse("old_call", "count", "old result"))).build();
        assertThat(client.generateReply(new Prompt(List.of(assistant, result, new UserMessage("Continue"))), null)
                .text()).isEqualTo("All done.");
        server.verify();
    }

    @Test
    void returnsReasoningAndMessageItemsForReplay() {
        var client = client("");
        server.expect(requestTo("https://example.test/v1/responses"))
                .andRespond(withSuccess(reasoningAnswerResponse("rs_1", "enc_1"), MediaType.APPLICATION_JSON));
        var result = client.generateReply(new Prompt(List.of(new UserMessage("Hi"))), null);
        assertThat(result.text()).isEqualTo("All done.");
        assertThat(result.replayItems()).hasSize(2);
        assertThat(result.replayItems().get(0).path("type").asText()).isEqualTo("reasoning");
        assertThat(result.replayItems().get(0).path("encrypted_content").asText()).isEqualTo("enc_1");
        assertThat(result.replayItems().get(1).path("type").asText()).isEqualTo("message");
        server.verify();
    }

    @Test
    void replaysStoredReasoningItemsBeforeAssistantText() {
        var client = client("");
        server.expect(requestTo("https://example.test/v1/responses"))
                .andExpect(jsonPath("$.input[0].type").value("reasoning"))
                .andExpect(jsonPath("$.input[0].encrypted_content").value("enc_1"))
                .andExpect(jsonPath("$.input[1].type").value("message"))
                .andExpect(jsonPath("$.input[1].content[0].text").value("Earlier answer"))
                .andExpect(jsonPath("$.input[2].role").value("user"))
                .andRespond(withSuccess(answerResponse(), MediaType.APPLICATION_JSON));
        var mapper = JsonSupport.mapper();
        var reasoning = mapper.createObjectNode().put("type", "reasoning").put("encrypted_content", "enc_1");
        var message = mapper.createObjectNode().put("type", "message").put("role", "assistant");
        message.putArray("content").addObject().put("type", "output_text").put("text", "Earlier answer");
        var replay = JsonSupport.write(List.of(reasoning, message));
        var assistant = AssistantMessage.builder().content("Earlier answer")
                .properties(Map.of(OpenAiResponsesChatClient.REPLAY_OUTPUT_ITEMS, replay)).build();
        assertThat(client.generateReply(new Prompt(List.of(assistant, new UserMessage("Continue"))), null)
                .text()).isEqualTo("All done.");
        server.verify();
    }

    @Test
    void mapsResponsesApiUsageOntoTokenCounts() {
        var client = client("low");
        server.expect(requestTo("https://example.test/v1/responses"))
                .andRespond(withSuccess("""
                        {"status":"completed","output":[{"type":"message","role":"assistant","content":[
                          {"type":"output_text","text":"All done."}]}],
                          "usage":{"input_tokens":12,"output_tokens":7,"total_tokens":19}}
                        """, MediaType.APPLICATION_JSON));
        var result = client.generateReply(new Prompt("Count"), List.of());
        assertThat(result.text()).isEqualTo("All done.");
        assertThat(result.usage().promptTokens()).isEqualTo(12L);
        assertThat(result.usage().completionTokens()).isEqualTo(7L);
        assertThat(result.usage().totalTokens()).isEqualTo(19L);
        server.verify();
    }

    @Test
    void returnsEmptyUsageWhenResponseHasNoUsage() {
        var client = client("low");
        server.expect(requestTo("https://example.test/v1/responses"))
                .andRespond(withSuccess(answerResponse(), MediaType.APPLICATION_JSON));
        var result = client.generateReply(new Prompt("Count"), List.of());
        assertThat(result.text()).isEqualTo("All done.");
        assertThat(result.usage().isEmpty()).isTrue();
        server.verify();
    }

    @Test
    void refusesIncompleteOutputBeforeExecutingTools() {
        var client = client("low");
        server.expect(requestTo("https://example.test/v1/responses"))
                .andRespond(withSuccess(callResponse("call_1").replace("completed", "incomplete"), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.generateReply(new Prompt("Count"), List.of(tool)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("incomplete");
        assertThat(tool.calls).isZero();
        server.verify();
    }

    @Test
    void rejectsUnknownTools() {
        var client = client("low");
        server.expect(requestTo("https://example.test/v1/responses"))
                .andRespond(withSuccess(callResponse("call_1").replace("count", "unknown"), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.generateReply(new Prompt("Count"), List.of(tool)))
                .hasMessageContaining("unknown or malformed");
        assertThat(tool.calls).isZero();
        server.verify();
    }

    @Test
    void propagatesHttpErrorsWithoutRetryingToolWorkflow() {
        var client = client("low");
        server.expect(requestTo("https://example.test/v1/responses"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).body("invalid request"));
        assertThatThrownBy(() -> client.generateReply(new Prompt("Count"), List.of(tool)))
                .isInstanceOf(HttpClientErrorException.BadRequest.class);
        assertThat(tool.calls).isZero();
        server.verify();
    }

    @Test
    void limitsToolRounds() {
        var client = client("low");
        for (int i = 0; i < 17; i++) {
            server.expect(requestTo("https://example.test/v1/responses"))
                    .andRespond(withSuccess(callResponse("call_" + i), MediaType.APPLICATION_JSON));
        }
        assertThatThrownBy(() -> client.generateReply(new Prompt("Count"), List.of(tool)))
                .hasMessageContaining("exceeded 16 tool rounds");
        assertThat(tool.calls).isEqualTo(16);
        server.verify();
    }

    @Test
    void executesMultipleCallsWithinOneRoundInParallel() throws Exception {
        // Parallelism is proven deterministically: the barrier only opens once all 3 calls are in flight at once.
        assumeTrue(Runtime.getRuntime().availableProcessors() >= 3, "needs 3 threads for parallel execution");
        var client = client("low");
        var slowTool = new SlowTool(new CyclicBarrier(3));
        server.expect(requestTo("https://example.test/v1/responses"))
                .andRespond(withSuccess("""
                        {"status":"completed","output":[
                          {"type":"function_call","call_id":"call_1","name":"search_memory","arguments":"{}"},
                          {"type":"function_call","call_id":"call_2","name":"search_memory","arguments":"{}"},
                          {"type":"function_call","call_id":"call_3","name":"search_memory","arguments":"{}"}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://example.test/v1/responses"))
                .andRespond(withSuccess(answerResponse(), MediaType.APPLICATION_JSON));

        assertThat(client.generateReply(new Prompt("Count"), List.of(slowTool)).text()).isEqualTo("All done.");
        assertThat(slowTool.calls.get()).isEqualTo(3);
        assertThat(slowTool.maxInFlight.get()).isEqualTo(3);
        server.verify();
    }

    @Test
    void executesStateChangingCallsWithinOneRoundSerially() {
        var client = client("low");
        var slowTool = new SlowCanvasTool();
        server.expect(requestTo("https://example.test/v1/responses"))
                .andRespond(withSuccess("""
                        {"status":"completed","output":[
                          {"type":"function_call","call_id":"call_1","name":"update_canvas","arguments":"{}"},
                          {"type":"function_call","call_id":"call_2","name":"update_canvas","arguments":"{}"},
                          {"type":"function_call","call_id":"call_3","name":"update_canvas","arguments":"{}"}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://example.test/v1/responses"))
                .andRespond(withSuccess(answerResponse(), MediaType.APPLICATION_JSON));

        assertThat(client.generateReply(new Prompt("Count"), List.of(slowTool)).text()).isEqualTo("All done.");
        // Mutating tools run serially: never more than one call in flight at a time.
        assertThat(slowTool.calls.get()).isEqualTo(3);
        assertThat(slowTool.maxInFlight.get()).isEqualTo(1);
        server.verify();
    }

    private String callResponse(String id) {
        return """
                {"status":"completed","output":[
                  {"type":"function_call","call_id":"%s","name":"count","arguments":"{}"}]}
                """.formatted(id);
    }

    private String reasoningAnswerResponse(String id, String encrypted) {
        return """
                {"status":"completed","output":[
                  {"type":"reasoning","id":"%s","encrypted_content":"%s","summary":[]},
                  {"type":"message","role":"assistant","content":[
                    {"type":"output_text","text":"All done."}]}]}
                """.formatted(id, encrypted);
    }

    private String answerResponse() {
        return """
                {"status":"completed","output":[{"type":"message","role":"assistant","content":[
                  {"type":"output_text","text":"All "},{"type":"output_text","text":"done."}]}]}
                """;
    }

    static class CounterTool {
        int calls;

        @Tool(name = "count", description = "Echo the given number, or increment the counter when absent")
        public String count(@org.springframework.ai.tool.annotation.ToolParam(description = "number to echo") Integer n) {
            calls++;
            return Integer.toString(n == null ? calls : n);
        }
    }

    static class SlowTool {
        final CyclicBarrier barrier;
        final AtomicInteger calls = new AtomicInteger();
        final AtomicInteger inFlight = new AtomicInteger();
        final AtomicInteger maxInFlight = new AtomicInteger();

        SlowTool(CyclicBarrier barrier) {
            this.barrier = barrier;
        }

        @Tool(name = "search_memory", description = "Wait at barrier then return ok")
        public String searchMemory() throws Exception {
            calls.incrementAndGet();
            maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
            try {
                barrier.await(5, TimeUnit.SECONDS);
            } finally {
                inFlight.decrementAndGet();
            }
            return "ok";
        }
    }

    static class SlowCanvasTool {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicInteger inFlight = new AtomicInteger();
        final AtomicInteger maxInFlight = new AtomicInteger();

        @Tool(name = "update_canvas", description = "Mutate canvas and track concurrency")
        public String updateCanvas() throws InterruptedException {
            calls.incrementAndGet();
            maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
            try {
                Thread.sleep(20);
            } finally {
                inFlight.decrementAndGet();
            }
            return "ok";
        }
    }
}
