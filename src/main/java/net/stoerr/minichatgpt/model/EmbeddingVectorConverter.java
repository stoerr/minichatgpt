package net.stoerr.minichatgpt.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.stoerr.minichatgpt.service.JsonSupport;

/**
 * JPA converter for embedding vectors stored as JSON.
 */
@Converter
public class EmbeddingVectorConverter implements AttributeConverter<List<Double>, String> {

    private static final TypeReference<List<Double>> TYPE = new TypeReference<>() { };

    @Override
    public String convertToDatabaseColumn(List<Double> attribute) {
        try {
            return JsonSupport.mapper().writeValueAsString(attribute == null ? List.of() : attribute);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Unable to serialize embedding", exception);
        }
    }

    @Override
    public List<Double> convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank()) {
            return new ArrayList<>();
        }
        try {
            return JsonSupport.mapper().readValue(dbData, TYPE);
        } catch (IOException exception) {
            throw new IllegalArgumentException("Unable to deserialize embedding", exception);
        }
    }
}
