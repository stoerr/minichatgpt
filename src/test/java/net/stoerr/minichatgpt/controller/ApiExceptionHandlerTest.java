package net.stoerr.minichatgpt.controller;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(OutputCaptureExtension.class)
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void handleUnexpectedLogsRequestAndStacktrace(CapturedOutput output) {
        HttpServletRequest request = request("GET", "/api/conversations/test/memory-settings", null);

        ResponseEntity<Map<String, String>> response = handler.handleUnexpected(new IllegalStateException("boom"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getBody()).containsEntry("detail", "java.lang.IllegalStateException: boom");
        assertThat(output.getOut())
                .contains("Unhandled exception for GET /api/conversations/test/memory-settings")
                .contains("java.lang.IllegalStateException: boom");
    }

    @Test
    void handleResponseStatusLogsServerErrors(CapturedOutput output) {
        HttpServletRequest request = request("POST", "/api/chat", "projectId=default");

        ResponseEntity<Map<String, String>> response = handler.handleResponseStatus(
                new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Model backend unavailable"),
                request
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).containsEntry("detail", "Model backend unavailable");
        assertThat(output.getOut())
                .contains("Request POST /api/chat?projectId=default failed with 500 Internal Server Error: Model backend unavailable")
                .contains("org.springframework.web.server.ResponseStatusException: 500 INTERNAL_SERVER_ERROR \"Model backend unavailable\"");
    }

    @Test
    void handleClientAbortReturnsNoContentWithoutErrorLog(CapturedOutput output) {
        HttpServletRequest request = request("GET", "/static/js/vendor/webrtcvad.js", null);

        ResponseEntity<Map<String, String>> response = handler.handleClientAbort(
                new ClientAbortException(new java.io.IOException("Broken pipe")),
                request
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(output.getOut())
                .doesNotContain("ERROR")
                .doesNotContain("Unhandled exception");
    }

    private HttpServletRequest request(String method, String uri, String queryString) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setQueryString(queryString);
        return request;
    }
}

