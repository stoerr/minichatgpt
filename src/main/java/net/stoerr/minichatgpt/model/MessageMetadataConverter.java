package net.stoerr.minichatgpt.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.io.IOException;
import net.stoerr.minichatgpt.service.JsonSupport;
import net.stoerr.minichatgpt.service.MessageMetadata;

@Converter
public class MessageMetadataConverter implements AttributeConverter<MessageMetadata, String> {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Override
    public String convertToDatabaseColumn(MessageMetadata attribute) {
        try {
            return OBJECT_MAPPER.writeValueAsString(attribute == null ? MessageMetadata.empty() : attribute);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Unable to serialize message metadata", exception);
        }
    }

    @Override
    public MessageMetadata convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank()) {
            return MessageMetadata.empty();
        }
        try {
            return OBJECT_MAPPER.readValue(dbData, MessageMetadata.class);
        } catch (IOException exception) {
            return MessageMetadata.empty();
        }
    }
}
