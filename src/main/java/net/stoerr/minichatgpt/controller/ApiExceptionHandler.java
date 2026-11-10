package net.stoerr.minichatgpt.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Maps common server exceptions to API error responses.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> handleResponseStatus(ResponseStatusException exception, HttpServletRequest request) {
        HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
        logException(status, request, exception, exception.getReason() == null ? status.getReasonPhrase() : exception.getReason());
        return ResponseEntity.status(status).body(Map.of("detail", exception.getReason() == null ? status.getReasonPhrase() : exception.getReason()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, String>> handleValidation(MethodArgumentNotValidException exception, HttpServletRequest request) {
        FieldError fieldError = exception.getBindingResult().getFieldErrors().stream().findFirst().orElse(null);
        String detail = fieldError == null ? "Validation failed" : fieldError.getDefaultMessage();
        log.warn("Request {} failed validation: {}", requestDescription(request), detail);
        return ResponseEntity.badRequest().body(Map.of("detail", detail));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<Map<String, String>> handleConstraintViolation(ConstraintViolationException exception, HttpServletRequest request) {
        log.warn("Request {} violated constraints: {}", requestDescription(request), exception.getMessage());
        return ResponseEntity.badRequest().body(Map.of("detail", exception.getMessage()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Map<String, String>> handleNoResource(NoResourceFoundException exception, HttpServletRequest request) {
        log.debug("No resource found for {}", requestDescription(request));
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, String>> handleUnexpected(Exception exception, HttpServletRequest request) {
        if (exception instanceof ResponseStatusException rse) {
            return handleResponseStatus(rse, request);
        }
        log.error("Unhandled exception for {}", requestDescription(request), exception);
        // Surface the exception's toString() to the caller (model) so it can see
        // the actual error instead of a generic message. The full stack trace stays
        // in the server log above.
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("detail", exception.toString()));
    }

    private void logException(HttpStatus status, HttpServletRequest request, Exception exception, String detail) {
        if (status.is5xxServerError()) {
            log.error("Request {} failed with {} {}: {}", requestDescription(request), status.value(), status.getReasonPhrase(), detail, exception);
            return;
        }
        log.warn("Request {} failed with {} {}: {}", requestDescription(request), status.value(), status.getReasonPhrase(), detail);
    }

    private String requestDescription(HttpServletRequest request) {
        if (request == null) {
            return "<unknown request>";
        }
        String queryString = request.getQueryString();
        return queryString == null || queryString.isBlank()
                ? request.getMethod() + " " + request.getRequestURI()
                : request.getMethod() + " " + request.getRequestURI() + "?" + queryString;
    }
}
