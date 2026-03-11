package net.stoerr.minichatgpt.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

class AuthenticationFailureHandlerTest {

    @Test
    void writeUnauthorizedSetsStatusContentTypeAndJsonBody() throws Exception {
        AuthenticationFailureHandler handler = new AuthenticationFailureHandler(new ObjectMapper());
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.writeUnauthorized(response, "Bad token");

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).isEqualTo("application/json");
        assertThat(response.getContentAsString()).isEqualTo("{\"detail\":\"Bad token\"}");
    }
}
