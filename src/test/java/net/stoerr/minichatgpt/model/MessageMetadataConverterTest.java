package net.stoerr.minichatgpt.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.stoerr.minichatgpt.service.MessageMetadata;
import net.stoerr.minichatgpt.service.SearchToolRun;
import org.junit.jupiter.api.Test;

class MessageMetadataConverterTest {

    private final MessageMetadataConverter converter = new MessageMetadataConverter();

    @Test
    void convertToDatabaseColumnSerializesSearchToolRuns() {
        MessageMetadata metadata = new MessageMetadata(List.of(
                new SearchToolRun("find docs", "Found two relevant sources")
        ));

        String json = converter.convertToDatabaseColumn(metadata);

        assertTrue(json.contains("\"search_tool_runs\""));
        assertTrue(json.contains("\"search_task\":\"find docs\""));
        assertTrue(json.contains("\"answer\":\"Found two relevant sources\""));
    }

    @Test
    void convertToDatabaseColumnUsesEmptyMetadataForNull() {
        String json = converter.convertToDatabaseColumn(null);

        assertEquals("{\"search_tool_runs\":[]}", json);
    }

    @Test
    void convertToEntityAttributeRoundTripsMetadata() {
        MessageMetadata metadata = new MessageMetadata(List.of(
                new SearchToolRun("weather Berlin", "12 C and cloudy"),
                new SearchToolRun("news", "No recent update")
        ));

        String json = converter.convertToDatabaseColumn(metadata);
        MessageMetadata restored = converter.convertToEntityAttribute(json);

        assertEquals(metadata, restored);
    }

    @Test
    void convertToEntityAttributeReturnsEmptyMetadataForBlankInput() {
        assertEquals(MessageMetadata.empty(), converter.convertToEntityAttribute(null));
        assertEquals(MessageMetadata.empty(), converter.convertToEntityAttribute(""));
        assertEquals(MessageMetadata.empty(), converter.convertToEntityAttribute("   "));
    }

    @Test
    void convertToEntityAttributeThrowsForMalformedJson() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> converter.convertToEntityAttribute("{not-json}")
        );

        assertEquals("Unable to deserialize message metadata", exception.getMessage());
        assertInstanceOf(com.fasterxml.jackson.core.JsonProcessingException.class, exception.getCause());
    }
}
