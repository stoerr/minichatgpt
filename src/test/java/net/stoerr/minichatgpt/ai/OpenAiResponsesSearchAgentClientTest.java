package net.stoerr.minichatgpt.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import net.stoerr.minichatgpt.service.JsonSupport;
import net.stoerr.minichatgpt.service.ModelLoggingService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class OpenAiResponsesSearchAgentClientTest {
    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://example.test")
            .defaultHeaders(headers -> headers.setBearerAuth("test-key"));
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final OpenAiResponsesSearchAgentClient client = new OpenAiResponsesSearchAgentClient(builder.build(),
            JsonSupport.mapper(), new ModelLoggingService(new MiniChatGptProperties()), "search-model");

    @Test
    void sendsWebSearchToolAndReturnsTrimmedOutputText() {
        server.expect(requestTo("https://example.test/v1/responses"))
                .andExpect(method(HttpMethod.POST)).andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(jsonPath("$.model").value("search-model"))
                .andExpect(jsonPath("$.input").value("search task"))
                .andExpect(jsonPath("$.instructions").exists())
                .andExpect(jsonPath("$.tools[0].type").value("web_search"))
                .andExpect(jsonPath("$.store").value(false))
                .andRespond(withSuccess("""
                        {"status":"completed","output":[
                          {"type":"web_search_call","id":"ws_1","status":"completed"},
                          {"type":"message","content":[{"type":"output_text","text":"  answer "},{"type":"output_text","text":"text  "}]}]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.search("  search task ")).isEqualTo("answer text");
        server.verify();
    }

    @Test
    void blankTaskReturnsEmptyWithoutRequest() {
        assertThat(client.search("   ")).isEmpty();
        server.verify();
    }

    @Test
    void incompleteResponseFails() {
        server.expect(requestTo("https://example.test/v1/responses"))
                .andRespond(withSuccess("{\"status\":\"incomplete\",\"output\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.search("task")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("incomplete");
    }

    @Test
    void httpErrorsPropagate() {
        server.expect(requestTo("https://example.test/v1/responses")).andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> client.search("task")).isInstanceOf(RuntimeException.class);
    }
}
