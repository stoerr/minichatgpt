package net.stoerr.minichatgpt.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class EmbeddingVectorConverterTest {

    private final EmbeddingVectorConverter converter = new EmbeddingVectorConverter();

    @Test
    void roundTripsEmbeddingValues() {
        List<Double> embedding = List.of(1.5, 2.5, 3.5);

        String json = converter.convertToDatabaseColumn(embedding);
        List<Double> restored = converter.convertToEntityAttribute(json);

        assertThat(restored).isEqualTo(embedding);
    }

    @Test
    void returnsEmptyListForBlankInput() {
        assertThat(converter.convertToEntityAttribute(null)).isEmpty();
        assertThat(converter.convertToEntityAttribute("")).isEmpty();
        assertThat(converter.convertToEntityAttribute("   ")).isEmpty();
    }

    @Test
    void throwsForMalformedJson() {
        assertThatThrownBy(() -> converter.convertToEntityAttribute("nope"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unable to deserialize embedding");
    }
}
