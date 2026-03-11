package net.stoerr.minichatgpt.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

        assertThat(json)
                .contains("\"search_tool_runs\"")
                .contains("\"search_task\":\"find docs\"")
                .contains("\"answer\":\"Found two relevant sources\"");
    }

    @Test
    void convertToDatabaseColumnUsesEmptyMetadataForNull() {
        String json = converter.convertToDatabaseColumn(null);

        assertThat(json).isEqualTo("{\"search_tool_runs\":[]}");
    }

    @Test
    void convertToEntityAttributeRoundTripsMetadata() {
        MessageMetadata metadata = new MessageMetadata(List.of(
                new SearchToolRun("weather Berlin", "12 C and cloudy"),
                new SearchToolRun("news", "No recent update")
        ));

        String json = converter.convertToDatabaseColumn(metadata);
        MessageMetadata restored = converter.convertToEntityAttribute(json);

        assertThat(restored).isEqualTo(metadata);
    }

    @Test
    void convertToEntityAttributeReturnsEmptyMetadataForBlankInput() {
        assertThat(converter.convertToEntityAttribute(null)).isEqualTo(MessageMetadata.empty());
        assertThat(converter.convertToEntityAttribute("")).isEqualTo(MessageMetadata.empty());
        assertThat(converter.convertToEntityAttribute("   ")).isEqualTo(MessageMetadata.empty());
    }

    @Test
    void convertToEntityAttributeThrowsForMalformedJson() {
        assertThatThrownBy(() -> converter.convertToEntityAttribute("{not-json}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unable to deserialize message metadata")
                .cause()
                .isInstanceOf(com.fasterxml.jackson.core.JsonProcessingException.class);
    }
}
