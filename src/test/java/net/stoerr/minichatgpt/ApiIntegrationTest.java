package net.stoerr.minichatgpt;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import net.stoerr.minichatgpt.ai.ChatClientFacade;
import net.stoerr.minichatgpt.ai.DocumentSummarizer;
import net.stoerr.minichatgpt.ai.EmbeddingService;
import net.stoerr.minichatgpt.ai.SearchAgentClient;
import net.stoerr.minichatgpt.ai.SpeechTranscriptionService;
import net.stoerr.minichatgpt.ai.TextToSpeechService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.ai.chat.prompt.Prompt;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:minichatgpt-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "minichatgpt.auth.token=test-token",
        "minichatgpt.sync.token=sync-token",
        "minichatgpt.openai.api-key=test-key"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Import(ApiIntegrationTest.TestAiConfiguration.class)
class ApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void requiresAppToken() throws Exception {
        mockMvc.perform(get("/api/conversations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid or missing X-APP-TOKEN header"));
    }

    @Test
    void chatFlowCreatesConversation() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hello world\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("echo: Hello world"))
                .andExpect(jsonPath("$.project_id").value("default"))
                .andReturn();

        JsonNode payload = objectMapper.readTree(result.getResponse().getContentAsByteArray());
        String conversationId = payload.get("conversation_id").asText();

        mockMvc.perform(get("/api/conversations/{id}", conversationId).header("X-APP-TOKEN", "test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(4))
                .andExpect(jsonPath("$.messages[0].role").value("assistant"))
                .andExpect(jsonPath("$.messages[1].role").value("tool"))
                .andExpect(jsonPath("$.messages[2].role").value("user"))
                .andExpect(jsonPath("$.messages[3].role").value("assistant"));
    }

    @Test
    void syncCrudAndDocumentLinkageWork() throws Exception {
        String contentBase64 = "aGVsbG8gc3luYw==";
        MvcResult create = mockMvc.perform(post("/api/projects/default/files")
                        .header("X-Sync-Token", "sync-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"path":"docs/hello.txt","md5":"9e235e9d6d102611d28218d26606b60f","content_base64":"aGVsbG8gc3luYw=="}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.path").value("docs/hello.txt"))
                .andReturn();

        JsonNode filePayload = objectMapper.readTree(create.getResponse().getContentAsByteArray());
        String fileId = filePayload.get("id").asText();

        mockMvc.perform(get("/api/projects/default/files/{id}", fileId).header("X-Sync-Token", "sync-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_base64").value(contentBase64));

        mockMvc.perform(get("/api/projects/default/documents").header("X-APP-TOKEN", "test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("docs/hello.txt"));
    }

    @Test
    void transcribeAndTtsEndpointsUseFallbackServices() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "speech.webm", "audio/webm", "bytes".getBytes());
        mockMvc.perform(multipart("/api/transcribe")
                        .file(file)
                        .header("X-APP-TOKEN", "test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transcript").value("stub transcript"));

        mockMvc.perform(post("/api/tts")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Read this aloud\"}"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("audio/wav"))
                .andExpect(content().bytes("stub audio".getBytes()));
    }

    @TestConfiguration
    static class TestAiConfiguration {

        @Bean
        @Primary
        ChatClientFacade testChatClientFacade() {
            return new ChatClientFacade() {
                @Override
                public String generateReply(Prompt prompt, List<Object> toolObjects) {
                    var messages = prompt.getInstructions();
                    if (messages.isEmpty()) {
                        return "";
                    }
                    return "echo: " + messages.get(messages.size() - 1).getText();
                }
            };
        }

        @Bean
        @Primary
        EmbeddingService testEmbeddingService() {
            return text -> List.of(1.0, 2.0, 3.0);
        }

        @Bean
        @Primary
        DocumentSummarizer testDocumentSummarizer() {
            return text -> "LLM:" + (text == null ? "" : text.substring(0, Math.min(20, text.length())).replace('\n', ' '));
        }

        @Bean
        @Primary
        SpeechTranscriptionService testSpeechTranscriptionService() {
            return (fileBytes, filename, mimeType, prompt) -> "stub transcript";
        }

        @Bean
        @Primary
        TextToSpeechService testTextToSpeechService() {
            return text -> new TextToSpeechService.SpeechResult("stub audio".getBytes(), "audio/wav");
        }

        @Bean
        @Primary
        SearchAgentClient testSearchAgentClient() {
            return new SearchAgentClient() {
                @Override
                public boolean isConfigured() {
                    return true;
                }

                @Override
                public String search(String task) {
                    return "search-results:" + task;
                }
            };
        }
    }
}
