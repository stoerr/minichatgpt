package net.stoerr.minichatgpt.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MemoryScopeConverterTest {

    private final MemoryScopeConverter converter = new MemoryScopeConverter();

    @Test
    void convertToDatabaseColumnUsesLowercaseApiValues() {
        assertThat(converter.convertToDatabaseColumn(MemoryScope.NONE)).isEqualTo("none");
        assertThat(converter.convertToDatabaseColumn(MemoryScope.PROJECT)).isEqualTo("project");
        assertThat(converter.convertToDatabaseColumn(MemoryScope.GLOBAL)).isEqualTo("global");
    }

    @Test
    void convertToEntityAttributeAcceptsLegacyAndApiFormats() {
        assertThat(converter.convertToEntityAttribute("NONE")).isEqualTo(MemoryScope.NONE);
        assertThat(converter.convertToEntityAttribute("project")).isEqualTo(MemoryScope.PROJECT);
        assertThat(converter.convertToEntityAttribute("GLOBAL")).isEqualTo(MemoryScope.GLOBAL);
        assertThat(converter.convertToEntityAttribute(" project ")).isEqualTo(MemoryScope.PROJECT);
    }

    @Test
    void convertToEntityAttributeMapsNullToNone() {
        assertThat(converter.convertToEntityAttribute(null)).isEqualTo(MemoryScope.NONE);
    }

    @Test
    void convertToEntityAttributeMapsUnexpectedStoredValuesToNone() {
        assertThat(converter.convertToEntityAttribute("")).isEqualTo(MemoryScope.NONE);
        assertThat(converter.convertToEntityAttribute("   ")).isEqualTo(MemoryScope.NONE);
        assertThat(converter.convertToEntityAttribute("mystery")).isEqualTo(MemoryScope.NONE);
    }
}

