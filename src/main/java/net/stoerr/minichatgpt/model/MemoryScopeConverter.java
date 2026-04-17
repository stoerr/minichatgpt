package net.stoerr.minichatgpt.model;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Persists memory scope values using API strings (lowercase) while accepting legacy enum-name values.
 */
@Converter(autoApply = false)
public class MemoryScopeConverter implements AttributeConverter<MemoryScope, String> {

    @Override
    public String convertToDatabaseColumn(MemoryScope attribute) {
        MemoryScope scope = attribute == null ? MemoryScope.NONE : attribute;
        return scope.apiValue();
    }

    @Override
    public MemoryScope convertToEntityAttribute(String dbData) {
        return MemoryScope.fromStoredValue(dbData);
    }
}

