package net.stoerr.minichatgpt.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.io.IOException;
import net.stoerr.minichatgpt.service.JsonSupport;
import net.stoerr.minichatgpt.service.MessageMetadata;

/**
 * JPA converter for persisted message metadata.
 */
@Converter
public class MessageMetadataConverter implements AttributeConverter<MessageMetadata, String> {

    @Override
    public String convertToDatabaseColumn(MessageMetadata attribute) {
        try {
            return JsonSupport.mapper().writeValueAsString(attribute == null ? MessageMetadata.empty() : attribute);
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
            return JsonSupport.mapper().readValue(dbData, MessageMetadata.class);
        } catch (IOException exception) {
            throw new IllegalArgumentException("Unable to deserialize message metadata", exception);
        }
    }
}
