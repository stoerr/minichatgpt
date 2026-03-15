package net.stoerr.minichatgpt.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Persistent memory scope selected per conversation.
 */
public enum MemoryScope {
    NONE("none"),
    PROJECT("project"),
    GLOBAL("global");

    private final String apiValue;

    MemoryScope(String apiValue) {
        this.apiValue = apiValue;
    }

    @JsonValue
    public String apiValue() {
        return apiValue;
    }

    @JsonCreator
    public static MemoryScope fromApiValue(String value) {
        if (value == null || value.isBlank()) {
            return NONE;
        }
        for (MemoryScope scope : values()) {
            if (scope.apiValue.equalsIgnoreCase(value) || scope.name().equalsIgnoreCase(value)) {
                return scope;
            }
        }
        throw new IllegalArgumentException("Unknown memory scope: " + value);
    }
}
