package net.stoerr.minichatgpt.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.io.IOException;
import java.util.List;
import net.stoerr.minichatgpt.service.JsonSupport;
import net.stoerr.minichatgpt.service.ToolCallSpec;

/**
 * JPA converter for persisted tool call specifications.
 */
@Converter
public class ToolCallSpecListConverter implements AttributeConverter<List<ToolCallSpec>, String> {

    @Override
    public String convertToDatabaseColumn(List<ToolCallSpec> attribute) {
        try {
            return JsonSupport.mapper().writeValueAsString(attribute == null ? List.of() : attribute);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Unable to serialize tool call list", exception);
        }
    }

    @Override
    public List<ToolCallSpec> convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank()) {
            return List.of();
        }
        try {
            return JsonSupport.mapper().readValue(dbData, new TypeReference<List<ToolCallSpec>>() { });
        } catch (IOException exception) {
            throw new IllegalArgumentException("Unable to deserialize tool call list", exception);
        }
    }
}
