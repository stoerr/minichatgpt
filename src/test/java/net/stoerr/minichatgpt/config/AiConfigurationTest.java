package net.stoerr.minichatgpt.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import net.stoerr.minichatgpt.ai.SpringAiChatClient;
import net.stoerr.minichatgpt.service.JsonSupport;
import net.stoerr.minichatgpt.service.ModelLoggingService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AiConfigurationTest {
    @Test
    void astraUsesResponsesWithConfiguredBaseUrlAndCredentials() {
        var properties = new MiniChatGptProperties();
        properties.getOpenai().setChatModel("gpt-6-astra");
        properties.getOpenai().setApiKey("test-key");
        properties.getOpenai().setBaseUrl("https://proxy.test/openai");
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var client = new AiConfiguration().chatClientFacade(mock(OpenAiChatModel.class), properties,
                builder, JsonSupport.mapper(), new ModelLoggingService(properties));
        server.expect(requestTo("https://proxy.test/openai/v1/responses"))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andRespond(withSuccess("""
                        {"status":"completed","output":[{"type":"message","content":[
                          {"type":"refusal","refusal":"Cannot help with that."}]}]}
                        """, MediaType.APPLICATION_JSON));
        assertThat(client.generateReply(new Prompt("Hello"), List.of()).text()).isEqualTo("Cannot help with that.");
        server.verify();
    }

    @Test
    void otherModelsKeepSpringAiChatClientByDefault() {
        var properties = new MiniChatGptProperties();
        assertThat(new AiConfiguration().chatClientFacade(mock(OpenAiChatModel.class), properties,
                RestClient.builder(), JsonSupport.mapper(), new ModelLoggingService(properties)))
                .isInstanceOf(SpringAiChatClient.class);
    }
}
