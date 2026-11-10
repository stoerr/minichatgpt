package net.stoerr.minichatgpt.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Verifies the ApiExceptionHandler can serialize its error responses even when the
 * failing handler would otherwise produce HTML (e.g. a page controller), which used to
 * fail with {@code HttpMessageNotWritableException: No converter ... Content-Type 'text/html'}.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:minichatgpt-aph-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "minichatgpt.auth.token=test-token",
        "minichatgpt.openai.api-key=test-key",
        "minichatgpt.server.static-dir=${java.io.tmpdir}/minichatgpt-aph-test"
})
@AutoConfigureMockMvc
class ApiExceptionHandlerIntegrationTest {

    /**
     * Mirrors HomeController: a plain {@code @Controller} whose exceptions would otherwise
     * be content-negotiated as {@code text/html}.
     */
    @Controller
    static class HtmlController {
        // A plain String-response controller whose exceptions would otherwise be treated
        // as an HTML-rendering failure. No `produces` constraint is set: the request is matched
        // purely by path so the method body actually runs (a `produces=text/html` restriction
        // makes Spring reject the request at handler lookup before the body is reached).
        @PostMapping("/html/boom")
        @ResponseBody
        String boom() {
            throw new IllegalStateException("page exploded");
        }
    }

    @Controller
    static class CssController {
        // Produces a media type (text/css) for which no HttpMessageConverter exists. The
        // exception resolver must still serialize the error body as JSON instead of failing
        // with "No converter for [class ...Map1] with preset Content-Type 'text/css'".
        @PostMapping("/css/boom")
        @ResponseBody
        String boom() {
            throw new IllegalStateException("style exploded");
        }
    }

    @TestConfiguration
    static class HtmlControllerConfig {
        @Bean
        HtmlController htmlController() {
            return new HtmlController();
        }

        @Bean
        CssController cssController() {
            return new CssController();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void unexpectedExceptionFromHtmlControllerIsSerializedAsJson() throws Exception {
        // The producible type of the failing controller is text/html; the advice must still
        // serialize the Map body as JSON instead of crashing with "No converter ... text/html".
        MvcResult result = mockMvc
                .perform(post("/html/boom").accept(MediaType.TEXT_HTML))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentType())
                .isEqualTo(MediaType.APPLICATION_JSON_VALUE);
        assertThat(result.getResponse().getContentAsString())
                .contains("java.lang.IllegalStateException: page exploded");
    }

    @Test
    void unexpectedExceptionFromCssControllerIsSerializedAsJson() throws Exception {
        MvcResult result = mockMvc
                .perform(post("/css/boom").accept(MediaType.TEXT_HTML))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentType())
                .isEqualTo(MediaType.APPLICATION_JSON_VALUE);
        assertThat(result.getResponse().getContentAsString())
                .contains("java.lang.IllegalStateException: style exploded");
    }
}
