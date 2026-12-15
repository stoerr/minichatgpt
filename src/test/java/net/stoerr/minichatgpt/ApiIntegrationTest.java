package net.stoerr.minichatgpt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.stream.StreamSupport;
import net.stoerr.minichatgpt.ai.ChatClientFacade;
import net.stoerr.minichatgpt.ai.DocumentSummarizer;
import net.stoerr.minichatgpt.ai.EmbeddingService;
import net.stoerr.minichatgpt.ai.GenerationResult;
import net.stoerr.minichatgpt.ai.SearchAgentClient;
import net.stoerr.minichatgpt.ai.SpeechTranscriptionService;
import net.stoerr.minichatgpt.ai.TitleGenerator;
import net.stoerr.minichatgpt.ai.TextToSpeechService;
import net.stoerr.minichatgpt.dto.TokenUsage;
import net.stoerr.minichatgpt.model.MemoryEntity;
import net.stoerr.minichatgpt.model.MemoryScope;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.MemoryRepository;
import net.stoerr.minichatgpt.repository.ProjectRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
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
@Import(ApiIntegrationTest.TestAiConfiguration.class)
class ApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MemoryRepository memoryRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * Reset the shared in-memory DB between tests instead of rebuilding the whole Spring
     * context (previously {@code @DirtiesContext} after each method, which was very slow).
     * Keeps only the seeded default project.
     */
    @org.junit.jupiter.api.BeforeEach
    void resetDatabase() {
        jdbcTemplate.execute("SET REFERENTIAL_INTEGRITY FALSE");
        for (String table : List.of("canvas_versions", "messages", "conversations", "advisors",
                "memories", "document_chunks", "documents", "kb_files", "projects")) {
            jdbcTemplate.execute("TRUNCATE TABLE " + table);
        }
        jdbcTemplate.execute(
                "merge into projects (id, name, description, notes, system_prompt, created_at, updated_at) "
                        + "key(id) values ('default', 'Default', '', '', '', current_timestamp(), current_timestamp())");
        jdbcTemplate.execute("SET REFERENTIAL_INTEGRITY TRUE");
    }

    private static final java.util.concurrent.atomic.AtomicReference<String> TEST_TITLE = new java.util.concurrent.atomic.AtomicReference<>();

    @Test
    void requiresAppToken() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/conversations")).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(objectMapper.readTree(result.getResponse().getContentAsByteArray()).path("detail").asText())
                .isEqualTo("Invalid or missing X-APP-TOKEN header");
    }

    @Test
    void advisorsDefaultToDisabledAndPersistEnabledFlag() throws Exception {
        // Defaults are seeded per project on first access and are all disabled.
        MvcResult initial = mockMvc.perform(get("/api/projects/default/advisors")
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        assertThat(initial.getResponse().getStatus()).isEqualTo(200);
        JsonNode advisors = objectMapper.readTree(initial.getResponse().getContentAsByteArray());
        assertThat(advisors.size()).isGreaterThan(0);
        for (JsonNode advisor : advisors) {
            assertThat(advisor.path("enabled").asBoolean()).isFalse();
        }

        // Updating an advisor with enabled=true persists the flag.
        JsonNode critic = advisors.get(0);
        String body = objectMapper.writeValueAsString(objectMapper.createObjectNode()
                .put("id", critic.path("id").asText())
                .put("icon", critic.path("icon").asText())
                .put("name", critic.path("name").asText())
                .put("system_prompt", critic.path("system_prompt").asText())
                .put("enabled", true));

        MvcResult updated = mockMvc.perform(put("/api/projects/default/advisors/" + critic.path("id").asText())
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        assertThat(updated.getResponse().getStatus()).isEqualTo(200);
        assertThat(objectMapper.readTree(updated.getResponse().getContentAsByteArray()).path("enabled").asBoolean()).isTrue();

        // Reading back reflects the persisted flag.
        MvcResult reloaded = mockMvc.perform(get("/api/projects/default/advisors")
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        JsonNode reloadedAdvisors = objectMapper.readTree(reloaded.getResponse().getContentAsByteArray());
        for (JsonNode advisor : reloadedAdvisors) {
            if (advisor.path("id").asText().equals(critic.path("id").asText())) {
                assertThat(advisor.path("enabled").asBoolean()).isTrue();
            } else {
                assertThat(advisor.path("enabled").asBoolean()).isFalse();
            }
        }
    }

    @Test
    void chatFlowCreatesConversation() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hello world\"}"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode payload = objectMapper.readTree(result.getResponse().getContentAsByteArray());
        assertThat(payload.path("reply").asText()).isEqualTo("echo: Hello world");
        assertThat(payload.path("project_id").asText()).isEqualTo("default");
        String conversationId = payload.get("conversation_id").asText();

        MvcResult detailResult = mockMvc.perform(get("/api/conversations/{id}", conversationId).header("X-APP-TOKEN", "test-token"))
                .andReturn();
        JsonNode detail = objectMapper.readTree(detailResult.getResponse().getContentAsByteArray());

        assertThat(detailResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(detail.path("messages")).hasSize(2);
        assertThat(detail.path("messages").get(0).path("role").asText()).isEqualTo("user");
        assertThat(detail.path("messages").get(1).path("role").asText()).isEqualTo("assistant");
    }

    @Test
    void editAssistantMessageKeepsRoleAndPreservesFollowingMessages() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hello\"}"))
                .andReturn();
        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsByteArray());
        String conversationId = created.path("conversation_id").asText();
        String firstAssistantId = created.path("messages").get(1).path("id").asText();

        mockMvc.perform(post("/api/chat")
                .header("X-APP-TOKEN", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conversation_id\":\"" + conversationId + "\",\"message\":\"Second\"}"))
                .andReturn();

        MvcResult editResult = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"conversation_id\":\"" + conversationId
                                + "\",\"edit_message_id\":\"" + firstAssistantId
                                + "\",\"message\":\"edited assistant text\"}"))
                .andReturn();
        assertThat(editResult.getResponse().getStatus()).isEqualTo(200);

        JsonNode edited = objectMapper.readTree(editResult.getResponse().getContentAsByteArray());
        assertThat(edited.path("messages")).hasSize(4);
        assertThat(edited.path("messages").get(0).path("role").asText()).isEqualTo("user");
        assertThat(edited.path("messages").get(0).path("content").asText()).isEqualTo("Hello");
        assertThat(edited.path("messages").get(1).path("role").asText()).isEqualTo("assistant");
        assertThat(edited.path("messages").get(1).path("content").asText()).isEqualTo("edited assistant text");
        // The rest of the conversation is preserved after the edited assistant message.
        assertThat(edited.path("messages").get(2).path("role").asText()).isEqualTo("user");
        assertThat(edited.path("messages").get(2).path("content").asText()).isEqualTo("Second");
        assertThat(edited.path("messages").get(3).path("role").asText()).isEqualTo("assistant");
        assertThat(edited.path("messages").get(3).path("content").asText()).isEqualTo("echo: Second");
    }

    @Test
    void canvasSaveWithStaleBaseReturnsConflictWithLatestCanvas() throws Exception {
        String conversationId = createConversation("canvas conflict");

        // Session A saves the canvas (no base → succeeds).
        ObjectNode firstSave = objectMapper.createObjectNode().put("canvas_markdown", "A version");
        MvcResult first = mockMvc.perform(put("/api/conversations/{id}/canvas", conversationId)
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(firstSave)))
                .andReturn();
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        String aUpdatedAt = objectMapper.readTree(first.getResponse().getContentAsByteArray()).path("canvas_updated_at").asText();

        // Session B saved based on an older timestamp → 409 + latest canvas state.
        ObjectNode stale = objectMapper.createObjectNode()
                .put("canvas_markdown", "B version")
                .put("base_canvas_updated_at", "2000-01-01T00:00:00Z");
        MvcResult conflict = mockMvc.perform(put("/api/conversations/{id}/canvas", conversationId)
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(stale)))
                .andReturn();
        assertThat(conflict.getResponse().getStatus()).isEqualTo(409);
        JsonNode conflictBody = objectMapper.readTree(conflict.getResponse().getContentAsByteArray());
        assertThat(conflictBody.path("canvas_markdown").asText()).isEqualTo("A version");
        assertThat(conflictBody.path("canvas_updated_at").asText()).isEqualTo(aUpdatedAt);

        // B retries with the correct base → succeeds.
        ObjectNode retry = objectMapper.createObjectNode()
                .put("canvas_markdown", "B version")
                .put("base_canvas_updated_at", aUpdatedAt);
        MvcResult retried = mockMvc.perform(put("/api/conversations/{id}/canvas", conversationId)
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(retry)))
                .andReturn();
        assertThat(retried.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void fullTextSearchFindsMessageContentAcrossConversations() throws Exception {
        String uniqueTerm = "Zerbroeselungs-Haftnotiz-" + System.nanoTime();
        MvcResult createResult = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                objectMapper.createObjectNode().put("message", uniqueTerm))))
                .andReturn();
        assertThat(createResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsByteArray());
        String conversationId = created.get("conversation_id").asText();

        MvcResult searchResult = mockMvc.perform(get("/api/search")
                        .param("q", "Haftnotiz")
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        assertThat(searchResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode hits = objectMapper.readTree(searchResult.getResponse().getContentAsByteArray());
        assertThat(hits).isNotEmpty();
        boolean found = false;
        for (JsonNode hit : hits) {
            if (hit.path("conversation_id").asText().equals(conversationId)) {
                found = true;
                assertThat(hit.path("content").asText()).contains("Haftnotiz");
                assertThat(hit.path("project_name").asText()).isNotEmpty();
                assertThat(hit.path("conversation_title").asText()).isNotEmpty();
                assertThat(hit.path("conversation_created_at").asText()).isNotBlank();
                assertThat(hit.path("conversation_updated_at").asText()).isNotBlank();
                assertThat(hit.path("conversation_size").asLong()).isPositive();
            }
        }
        assertThat(found).as("search hit for the created conversation").isTrue();
    }

    @Test
    void fullTextSearchRejectsBlankQuery() throws Exception {
        MvcResult searchResult = mockMvc.perform(get("/api/search")
                        .param("q", "   ")
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        assertThat(searchResult.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void fullTextSearchNormalizesWhitespaceAcrossMessageAndQuery() throws Exception {
        // The echoed content contains the term as supplied, with tabs/newlines as separators.
        String uniqueTerm = "WhitespaceNormalisierung\tmit\tTab\nund\nNewline-" + System.nanoTime();
        MvcResult createResult = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                objectMapper.createObjectNode().put("message", uniqueTerm))))
                .andReturn();
        assertThat(createResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsByteArray());
        String conversationId = created.get("conversation_id").asText();

        // Query collapses tabs/newlines to single spaces; should still match the raw content.
        MvcResult searchResult = mockMvc.perform(get("/api/search")
                        .param("q", "WhitespaceNormalisierung mit Tab und Newline")
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        assertThat(searchResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode hits = objectMapper.readTree(searchResult.getResponse().getContentAsByteArray());
        boolean found = false;
        for (JsonNode hit : hits) {
            if (hit.path("conversation_id").asText().equals(conversationId)) {
                found = true;
            }
        }
        assertThat(found).as("search hit with whitespace normalization").isTrue();
    }

    @Test
    void fullTextSearchIsCaseInsensitive() throws Exception {
        // Mixed-case term stored in the message; a differently-mixed-case query must still match.
        String uniqueTerm = "MiXeDcAsE-Suchbegriff-" + System.nanoTime();
        MvcResult createResult = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                objectMapper.createObjectNode().put("message", uniqueTerm))))
                .andReturn();
        assertThat(createResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsByteArray());
        String conversationId = created.get("conversation_id").asText();

        MvcResult searchResult = mockMvc.perform(get("/api/search")
                        .param("q", "mIxedCasE-sUcHbEgRiFf")
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        assertThat(searchResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode hits = objectMapper.readTree(searchResult.getResponse().getContentAsByteArray());
        boolean found = false;
        for (JsonNode hit : hits) {
            if (hit.path("conversation_id").asText().equals(conversationId)) {
                found = true;
            }
        }
        assertThat(found).as("search hit with differing case in query").isTrue();
    }

    @Test
    void fullTextSearchFiltersByProject() throws Exception {
        String term = "ProjektfilterSuchbegriff-" + System.nanoTime();

        // Create a dedicated project and a chat inside it with the term.
        MvcResult projectResult = mockMvc.perform(post("/api/projects")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                objectMapper.createObjectNode()
                                        .put("name", "SearchFilterProject-" + System.nanoTime()))))
                .andReturn();
        assertThat(projectResult.getResponse().getStatus()).isEqualTo(201);
        String filterProjectId = objectMapper.readTree(projectResult.getResponse().getContentAsByteArray())
                .path("id").asText();
        assertThat(filterProjectId).isNotEmpty();

        // Chat in the filtered project.
        MvcResult inProject = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                objectMapper.createObjectNode()
                                        .put("project_id", filterProjectId)
                                        .put("message", term))))
                .andReturn();
        assertThat(inProject.getResponse().getStatus()).isEqualTo(200);
        String inProjectConversation = objectMapper.readTree(inProject.getResponse().getContentAsByteArray())
                .path("conversation_id").asText();

        // Chat in the default project with the same term.
        MvcResult defaultChat = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                objectMapper.createObjectNode().put("message", term))))
                .andReturn();
        assertThat(defaultChat.getResponse().getStatus()).isEqualTo(200);
        String defaultConversation = objectMapper.readTree(defaultChat.getResponse().getContentAsByteArray())
                .path("conversation_id").asText();

        MvcResult fullResult = mockMvc.perform(get("/api/search")
                        .param("q", "ProjektfilterSuchbegriff")
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        assertThat(fullResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode fullHits = objectMapper.readTree(fullResult.getResponse().getContentAsByteArray());
        assertThat(idsOfConversations(fullHits)).contains(inProjectConversation, defaultConversation);

        // Restricting to the filter project should exclude the default-project chat.
        MvcResult filteredResult = mockMvc.perform(get("/api/search")
                        .param("q", "ProjektfilterSuchbegriff")
                        .param("project_id", filterProjectId)
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        assertThat(filteredResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode filteredHits = objectMapper.readTree(filteredResult.getResponse().getContentAsByteArray());
        assertThat(idsOfConversations(filteredHits)).contains(inProjectConversation)
                .doesNotContain(defaultConversation);
    }

    private static List<String> idsOfConversations(JsonNode hits) {
        List<String> ids = new java.util.ArrayList<>();
        for (JsonNode hit : hits) {
            ids.add(hit.path("conversation_id").asText());
        }
        return ids;
    }

    @Test
    void duplicateConversationCopiesMessagesAndCreatesNewConversation() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hello duplicate\"}"))
                .andReturn();

        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsByteArray());
        String conversationId = created.path("conversation_id").asText();

        MvcResult duplicateResult = mockMvc.perform(post("/api/conversations/{id}/duplicate", conversationId)
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();

        assertThat(duplicateResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode duplicated = objectMapper.readTree(duplicateResult.getResponse().getContentAsByteArray());
        assertThat(duplicated.path("id").asText()).isNotEqualTo(conversationId);
        assertThat(duplicated.path("title").asText()).isEqualTo(created.path("title").asText() + " (Copy)");
        assertThat(duplicated.path("project_id").asText()).isEqualTo(created.path("project_id").asText());
        assertThat(duplicated.path("messages")).hasSize(2);
        assertThat(duplicated.path("messages").get(0).path("content").asText()).isEqualTo("Hello duplicate");
        assertThat(duplicated.path("messages").get(1).path("content").asText()).isEqualTo("echo: Hello duplicate");

        MvcResult copyOfCopyResult = mockMvc.perform(post("/api/conversations/{id}/duplicate", duplicated.path("id").asText())
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();

        assertThat(copyOfCopyResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode copyOfCopy = objectMapper.readTree(copyOfCopyResult.getResponse().getContentAsByteArray());
        assertThat(copyOfCopy.path("title").asText()).isEqualTo(created.path("title").asText() + " (Copy 2)");

        MvcResult listResult = mockMvc.perform(get("/api/conversations")
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        JsonNode conversations = objectMapper.readTree(listResult.getResponse().getContentAsByteArray());
        assertThat(conversations).hasSize(3);
    }

    @Test
    void memorySettingsPersistOnConversationAndCanBeUpdated() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Remember me","memory_scope":"project","automatic_memory_read":true,"memory_write_enabled":false}
                                """))
                .andReturn();

        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsByteArray());
        String conversationId = created.path("conversation_id").asText();
        assertThat(created.path("memory_scope").asText()).isEqualTo("project");
        assertThat(created.path("automatic_memory_read").asBoolean()).isTrue();
        assertThat(created.path("memory_write_enabled").asBoolean()).isFalse();

        MvcResult updateResult = mockMvc.perform(post("/api/conversations/{id}/memory-settings", conversationId)
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"memory_scope":"global","automatic_memory_read":false,"memory_write_enabled":true}
                                """))
                .andReturn();

        JsonNode updated = objectMapper.readTree(updateResult.getResponse().getContentAsByteArray());
        assertThat(updated.path("memory_scope").asText()).isEqualTo("global");
        assertThat(updated.path("automatic_memory_read").asBoolean()).isFalse();
        assertThat(updated.path("memory_write_enabled").asBoolean()).isTrue();

        MvcResult detailResult = mockMvc.perform(get("/api/conversations/{id}", conversationId)
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        JsonNode detail = objectMapper.readTree(detailResult.getResponse().getContentAsByteArray());
        assertThat(detail.path("memory_scope").asText()).isEqualTo("global");
        assertThat(detail.path("automatic_memory_read").asBoolean()).isFalse();
        assertThat(detail.path("memory_write_enabled").asBoolean()).isTrue();
    }

    @Test
    void memorySettingsRecoverFromDirtyStoredScopeValues() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{" +
                                "\"message\":\"Remember padded scope\"," +
                                "\"memory_scope\":\"project\"," +
                                "\"automatic_memory_read\":true," +
                                "\"memory_write_enabled\":true}"))
                .andReturn();

        String conversationId = objectMapper.readTree(createResult.getResponse().getContentAsByteArray())
                .path("conversation_id").asText();

        jdbcTemplate.update("update conversations set memory_scope = ? where id = ?", " project ", conversationId);

        MvcResult paddedDetailResult = mockMvc.perform(get("/api/conversations/{id}", conversationId)
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();

        assertThat(paddedDetailResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode paddedDetail = objectMapper.readTree(paddedDetailResult.getResponse().getContentAsByteArray());
        assertThat(paddedDetail.path("memory_scope").asText()).isEqualTo("project");

        jdbcTemplate.update("update conversations set memory_scope = ? where id = ?", "mystery", conversationId);

        MvcResult updateResult = mockMvc.perform(post("/api/conversations/{id}/memory-settings", conversationId)
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{" +
                                "\"memory_scope\":\"global\"," +
                                "\"automatic_memory_read\":false," +
                                "\"memory_write_enabled\":true}"))
                .andReturn();

        assertThat(updateResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode updated = objectMapper.readTree(updateResult.getResponse().getContentAsByteArray());
        assertThat(updated.path("memory_scope").asText()).isEqualTo("global");
    }

    @Test
    void regenerateTitleUsesTitleGeneratorAndKeepsTitleWhenItYieldsNothing() throws Exception {
        MvcResult create = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Regenerate me\"}"))
                .andReturn();
        String conversationId = objectMapper.readTree(create.getResponse().getContentAsByteArray())
                .path("conversation_id").asText();

        try {
            TEST_TITLE.set("KI Titel");
            MvcResult regenerated = mockMvc.perform(post("/api/conversations/{id}/regenerate-title", conversationId)
                            .header("X-APP-TOKEN", "test-token"))
                    .andReturn();
            assertThat(regenerated.getResponse().getStatus()).isEqualTo(200);
            assertThat(objectMapper.readTree(regenerated.getResponse().getContentAsByteArray())
                    .path("title").asText()).isEqualTo("KI Titel");

            TEST_TITLE.set(null);
            MvcResult kept = mockMvc.perform(post("/api/conversations/{id}/regenerate-title", conversationId)
                            .header("X-APP-TOKEN", "test-token"))
                    .andReturn();
            assertThat(objectMapper.readTree(kept.getResponse().getContentAsByteArray())
                    .path("title").asText()).isEqualTo("KI Titel");
        } finally {
            TEST_TITLE.set(null);
        }
    }

    @Test
    void conversationsCanBeMarkedAsFavoriteAndListFavoritesFirst() throws Exception {
        MvcResult firstCreate = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"First chat\"}"))
                .andReturn();
        String firstConversationId = objectMapper.readTree(firstCreate.getResponse().getContentAsByteArray())
                .path("conversation_id").asText();

        MvcResult secondCreate = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Second chat\"}"))
                .andReturn();
        String secondConversationId = objectMapper.readTree(secondCreate.getResponse().getContentAsByteArray())
                .path("conversation_id").asText();

        MvcResult favoriteResult = mockMvc.perform(post("/api/conversations/{id}/favorite", firstConversationId)
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"favorite\":true}"))
                .andReturn();

        assertThat(favoriteResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode favoritePayload = objectMapper.readTree(favoriteResult.getResponse().getContentAsByteArray());
        assertThat(favoritePayload.path("favorite").asBoolean()).isTrue();

        MvcResult detailResult = mockMvc.perform(get("/api/conversations/{id}", firstConversationId)
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        JsonNode detail = objectMapper.readTree(detailResult.getResponse().getContentAsByteArray());
        assertThat(detail.path("favorite").asBoolean()).isTrue();

        MvcResult listResult = mockMvc.perform(get("/api/conversations")
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        JsonNode conversations = objectMapper.readTree(listResult.getResponse().getContentAsByteArray());
        List<JsonNode> matchingConversations = StreamSupport.stream(conversations.spliterator(), false)
                .filter(node -> {
                    String id = node.path("id").asText();
                    return firstConversationId.equals(id) || secondConversationId.equals(id);
                })
                .toList();
        assertThat(matchingConversations).hasSize(2);
        assertThat(matchingConversations.get(0).path("id").asText()).isEqualTo(firstConversationId);
        assertThat(matchingConversations.get(0).path("favorite").asBoolean()).isTrue();
        assertThat(matchingConversations.get(1).path("id").asText()).isEqualTo(secondConversationId);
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
                .andReturn();

        assertThat(create.getResponse().getStatus()).isEqualTo(201);
        JsonNode filePayload = objectMapper.readTree(create.getResponse().getContentAsByteArray());
        assertThat(filePayload.path("path").asText()).isEqualTo("docs/hello.txt");
        String fileId = filePayload.get("id").asText();

        MvcResult fileDetailResult = mockMvc.perform(get("/api/projects/default/files/{id}", fileId).header("X-Sync-Token", "sync-token"))
                .andReturn();
        JsonNode fileDetail = objectMapper.readTree(fileDetailResult.getResponse().getContentAsByteArray());
        assertThat(fileDetailResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(fileDetail.path("content_base64").asText()).isEqualTo(contentBase64);

        MvcResult documentsResult = mockMvc.perform(get("/api/projects/default/documents").header("X-APP-TOKEN", "test-token"))
                .andReturn();
        JsonNode documents = objectMapper.readTree(documentsResult.getResponse().getContentAsByteArray());
        assertThat(documentsResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(documents).isNotEmpty();
        assertThat(documents).anySatisfy(document -> assertThat(document.path("name").asText()).isEqualTo("docs/hello.txt"));
    }

    @Test
    void canvasVersionLabelCanBeSetTrimmedAndCleared() throws Exception {
        String conversationId = createConversation("canvas label");
        ObjectNode save = objectMapper.createObjectNode().put("canvas_markdown", "labelled content");
        mockMvc.perform(put("/api/conversations/{id}/canvas", conversationId)
                .header("X-APP-TOKEN", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(save)));

        MvcResult list = mockMvc.perform(get("/api/conversations/{id}/canvas/versions", conversationId)
                .header("X-APP-TOKEN", "test-token")).andReturn();
        assertThat(list.getResponse().getStatus()).isEqualTo(200);
        JsonNode firstVersion = objectMapper.readTree(list.getResponse().getContentAsByteArray()).get(0);
        assertThat(firstVersion.path("label").isNull()).isTrue();
        int version = firstVersion.path("version").asInt();

        MvcResult set = mockMvc.perform(put("/api/conversations/{id}/canvas/versions/{v}/label", conversationId, version)
                .header("X-APP-TOKEN", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(objectMapper.createObjectNode().put("label", "  First draft  ")))).andReturn();
        assertThat(set.getResponse().getStatus()).isEqualTo(200);
        assertThat(objectMapper.readTree(set.getResponse().getContentAsByteArray()).path("label").asText()).isEqualTo("First draft");

        MvcResult fetched = mockMvc.perform(get("/api/conversations/{id}/canvas/versions/{v}", conversationId, version)
                .header("X-APP-TOKEN", "test-token")).andReturn();
        assertThat(objectMapper.readTree(fetched.getResponse().getContentAsByteArray()).path("label").asText()).isEqualTo("First draft");

        MvcResult tooLong = mockMvc.perform(put("/api/conversations/{id}/canvas/versions/{v}/label", conversationId, version)
                .header("X-APP-TOKEN", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(objectMapper.createObjectNode().put("label", "x".repeat(201))))).andReturn();
        assertThat(tooLong.getResponse().getStatus()).isEqualTo(400);

        MvcResult cleared = mockMvc.perform(put("/api/conversations/{id}/canvas/versions/{v}/label", conversationId, version)
                .header("X-APP-TOKEN", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(objectMapper.createObjectNode().put("label", "   ")))).andReturn();
        assertThat(cleared.getResponse().getStatus()).isEqualTo(200);
        assertThat(objectMapper.readTree(cleared.getResponse().getContentAsByteArray()).path("label").isNull()).isTrue();
    }

    @Test
    void canvasCanBeUploadedToAndLoadedFromProjectDocumentStore() throws Exception {
        MvcResult createConversation = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Create conversation","project_id":"default","canvas_markdown":"# Canvas draft","canvas_enabled":true}
                                """))
                .andReturn();
        JsonNode created = objectMapper.readTree(createConversation.getResponse().getContentAsByteArray());
        String conversationId = created.path("conversation_id").asText();

        MvcResult uploadResult = mockMvc.perform(post("/api/conversations/{id}/canvas/upload", conversationId)
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"new_document_name":"docs/canvas.md"}
                                """))
                .andReturn();

        assertThat(uploadResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode uploaded = objectMapper.readTree(uploadResult.getResponse().getContentAsByteArray());
        assertThat(uploaded.path("linked_document").path("name").asText()).isEqualTo("docs/canvas.md");

        MvcResult documentsResult = mockMvc.perform(get("/api/projects/default/documents")
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        JsonNode documents = objectMapper.readTree(documentsResult.getResponse().getContentAsByteArray());
        assertThat(documents).hasSize(1);
        String documentId = documents.get(0).path("id").asText();

        MvcResult loadResult = mockMvc.perform(post("/api/conversations/{id}/canvas/load", conversationId)
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"document_id":"%s"}
                                """.formatted(documentId)))
                .andReturn();

        assertThat(loadResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode loaded = objectMapper.readTree(loadResult.getResponse().getContentAsByteArray());
        assertThat(loaded.path("canvas_markdown").asText()).isEqualTo("# Canvas draft");
        assertThat(loaded.path("linked_document").path("id").asText()).isEqualTo(documentId);

        MvcResult detailResult = mockMvc.perform(get("/api/conversations/{id}", conversationId)
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        JsonNode detail = objectMapper.readTree(detailResult.getResponse().getContentAsByteArray());
        assertThat(detail.path("linked_document").path("name").asText()).isEqualTo("docs/canvas.md");
    }

    @Test
    void transcribeAndTtsEndpointsUseFallbackServices() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "speech.webm", "audio/webm", "bytes".getBytes());
        MvcResult transcriptResult = mockMvc.perform(multipart("/api/transcribe")
                        .file(file)
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        JsonNode transcript = objectMapper.readTree(transcriptResult.getResponse().getContentAsByteArray());
        assertThat(transcriptResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(transcript.path("transcript").asText()).isEqualTo("stub transcript");

        MvcResult ttsResult = mockMvc.perform(post("/api/tts")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Read this aloud\"}"))
                .andReturn();
        assertThat(ttsResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(ttsResult.getResponse().getContentType()).isEqualTo("audio/wav");
        assertThat(ttsResult.getResponse().getContentAsByteArray()).isEqualTo("stub audio".getBytes());
    }

    @Test
    void memoryManagementEndpointsListUpdateAndDeleteMemories() throws Exception {
        ProjectEntity project = projectRepository.findById("default").orElseThrow();
        MemoryEntity globalMemory = memory("global-memory", MemoryScope.GLOBAL, null, "Global content", "global_key");
        MemoryEntity projectMemory = memory("project-memory", MemoryScope.PROJECT, project, "Project content", "project_key");
        memoryRepository.save(globalMemory);
        memoryRepository.save(projectMemory);

        MvcResult globalListResult = mockMvc.perform(get("/api/memories")
                        .header("X-APP-TOKEN", "test-token")
                        .param("scope", "global"))
                .andReturn();
        JsonNode globalList = objectMapper.readTree(globalListResult.getResponse().getContentAsByteArray());
        assertThat(globalListResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(globalList).anySatisfy(item -> assertThat(item.path("id").asText()).isEqualTo("global-memory"));

        MvcResult projectListResult = mockMvc.perform(get("/api/memories")
                        .header("X-APP-TOKEN", "test-token")
                        .param("scope", "project")
                        .param("projectId", "default"))
                .andReturn();
        JsonNode projectList = objectMapper.readTree(projectListResult.getResponse().getContentAsByteArray());
        assertThat(projectListResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(projectList).anySatisfy(item -> assertThat(item.path("id").asText()).isEqualTo("project-memory"));

        MvcResult updateResult = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/memories/{id}", "project-memory")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"summary":"updated_key","content":"Updated project content"}
                                """))
                .andReturn();
        JsonNode updated = objectMapper.readTree(updateResult.getResponse().getContentAsByteArray());
        assertThat(updateResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(updated.path("summary").asText()).isEqualTo("updated_key");
        assertThat(updated.path("content").asText()).isEqualTo("Updated project content");

        MvcResult createResult = mockMvc.perform(post("/api/memories")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"scope":"project","project_id":"default","summary":"created_key","content":"Created memory"}
                                """))
                .andReturn();
        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsByteArray());
        assertThat(createResult.getResponse().getStatus()).isEqualTo(201);
        assertThat(created.path("summary").asText()).isEqualTo("created_key");
        assertThat(created.path("project_id").asText()).isEqualTo("default");

        MvcResult deleteResult = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/memories/{id}", "global-memory")
                        .header("X-APP-TOKEN", "test-token"))
                .andReturn();
        assertThat(deleteResult.getResponse().getStatus()).isEqualTo(204);
        assertThat(memoryRepository.findById("global-memory")).isEmpty();
    }

    private MemoryEntity memory(String id, MemoryScope scope, ProjectEntity project, String content, String summary) {        MemoryEntity entity = new MemoryEntity();
        entity.setId(id);
        entity.setScope(scope);
        entity.setProject(project);
        entity.setContent(content);
        entity.setSummary(summary);
        entity.setEmbedding(List.of(1.0, 2.0, 3.0));
        entity.setEmbeddingNorm(Math.sqrt(14.0));
        entity.setCreatedAt(java.time.Instant.parse("2026-01-01T00:00:00Z"));
        entity.setUpdatedAt(java.time.Instant.parse("2026-01-01T00:00:00Z"));
        return entity;
    }

    private String createConversation(String message) throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/chat")
                        .header("X-APP-TOKEN", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                objectMapper.createObjectNode().put("message", message))))
                .andReturn();
        assertThat(createResult.getResponse().getStatus()).isEqualTo(200);
        return objectMapper.readTree(createResult.getResponse().getContentAsByteArray()).path("conversation_id").asText();
    }

    @TestConfiguration
    static class TestAiConfiguration {

        @Bean
        @Primary
        ChatClientFacade testChatClientFacade() {
            return new ChatClientFacade() {
                @Override
                public GenerationResult generateReply(Prompt prompt, List<Object> toolObjects) {
                    var messages = prompt.getInstructions();
                    if (messages.isEmpty()) {
                        return new GenerationResult("", new TokenUsage(null, null, null));
                    }
                    return new GenerationResult("echo: " + messages.get(messages.size() - 1).getText(),
                            new TokenUsage(null, null, null));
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
        TitleGenerator testTitleGenerator() {
            return (userMessage, assistantReply) -> TEST_TITLE.get();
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
