package net.stoerr.minichatgpt.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Shared JSON serialization helpers used across the application.
 */
@Component
public final class JsonSupport {

    private static volatile ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    public JsonSupport(ObjectMapper objectMapper) {
        JsonSupport.objectMapper = objectMapper;
    }

    public static ObjectMapper mapper() {
        return objectMapper;
    }

    public static String write(Object value) {
        try {
            return mapper().writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static String quote(String value) {
        return write(value);
    }

    public static <T> T convert(Object value, Class<T> type) {
        return mapper().convertValue(value, type);
    }

    public static <T> T convert(Object value, TypeReference<T> type) {
        return mapper().convertValue(value, type);
    }

    public static Map<String, Object> asMap(Object value) {
        if (value == null) {
            return Map.of();
        }
        return convert(value, new TypeReference<Map<String, Object>>() { });
    }
}
