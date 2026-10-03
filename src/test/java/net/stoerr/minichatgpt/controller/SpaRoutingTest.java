package net.stoerr.minichatgpt.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Verifies that the frontend is served at the root and that REST-style SPA routes
 * (e.g. /project/&lt;id&gt;/chat/&lt;id&gt;) fall back to index.html on reload, while API
 * paths are left alone (404).
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:minichatgpt-hc-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "minichatgpt.auth.token=test-token",
        "minichatgpt.openai.api-key=test-key",
        "minichatgpt.server.static-dir=${java.io.tmpdir}/minichatgpt-hc-test"
})
@AutoConfigureMockMvc
class SpaRoutingTest {

    static {
        Path dir = Path.of(System.getProperty("java.io.tmpdir"), "minichatgpt-hc-test");
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("index.html"), "<html>MiniChatGPT SPA</html>");
            Files.write(dir.resolve("favicon.ico"), new byte[] {0, 0, 1, 0});
        } catch (IOException e) {
            throw new IllegalStateException("Could not prepare static dir for test", e);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void servesIndexAtRoot() throws Exception {
        MvcResult result = mockMvc.perform(get("/")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("MiniChatGPT SPA");
        // Guards against the JSON content-negotiation default (WebConfiguration) leaking into the
        // frontend page via HomeController.
        assertThat(result.getResponse().getContentType()).isEqualTo("text/html");
    }

    @Test
    void servesFaviconWithImageContentType() throws Exception {
        MvcResult result = mockMvc.perform(get("/favicon.ico")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentType()).startsWith("image/");
    }

    @Test
    void spaFallbackServesIndexForProjectRoute() throws Exception {
        MvcResult result = mockMvc.perform(get("/project/default")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("MiniChatGPT SPA");
    }

    @Test
    void spaFallbackServesIndexForProjectChatRoute() throws Exception {
        MvcResult result = mockMvc.perform(get("/project/default/chat/1234-5678")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("MiniChatGPT SPA");
    }

    @Test
    void apiPathsAreNotServedBySpaFallback() throws Exception {
        // /api paths are guarded by the app-token filter; pass the token so the request reaches
        // the resource layer and we can assert that the SPA fallback does NOT swallow API paths.
        MvcResult result = mockMvc.perform(get("/api/does-not-exist").header("X-APP-TOKEN", "test-token")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
    }
}
