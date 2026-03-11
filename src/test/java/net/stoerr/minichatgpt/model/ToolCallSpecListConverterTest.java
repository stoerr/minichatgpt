package net.stoerr.minichatgpt.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import net.stoerr.minichatgpt.service.ToolCallSpec;
import org.junit.jupiter.api.Test;

class ToolCallSpecListConverterTest {

    private final ToolCallSpecListConverter converter = new ToolCallSpecListConverter();

    @Test
    void roundTripsToolCallList() {
        List<ToolCallSpec> toolCalls = List.of(
                ToolCallSpec.of("call-1", "search_documentstore", "{\"query\":\"q\"}")
        );

        String json = converter.convertToDatabaseColumn(toolCalls);
        List<ToolCallSpec> restored = converter.convertToEntityAttribute(json);

        assertThat(restored).isEqualTo(toolCalls);
    }

    @Test
    void returnsEmptyListForBlankInput() {
        assertThat(converter.convertToEntityAttribute(null)).isEmpty();
        assertThat(converter.convertToEntityAttribute("")).isEmpty();
        assertThat(converter.convertToEntityAttribute("   ")).isEmpty();
    }

    @Test
    void throwsForMalformedJson() {
        assertThatThrownBy(() -> converter.convertToEntityAttribute("{bad-json}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unable to deserialize tool call list");
    }
}
