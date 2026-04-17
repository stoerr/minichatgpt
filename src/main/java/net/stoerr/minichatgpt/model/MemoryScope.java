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
        String normalized = normalize(value);
        if (normalized == null) {
            return NONE;
        }
        MemoryScope scope = findMatching(normalized);
        if (scope != null) {
            return scope;
        }
        throw new IllegalArgumentException("Unknown memory scope: " + value);
    }

    public static MemoryScope fromStoredValue(String value) {
        String normalized = normalize(value);
        if (normalized == null) {
            return NONE;
        }
        MemoryScope scope = findMatching(normalized);
        return scope == null ? NONE : scope;
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static MemoryScope findMatching(String value) {
        for (MemoryScope scope : values()) {
            if (scope.apiValue.equalsIgnoreCase(value) || scope.name().equalsIgnoreCase(value)) {
                return scope;
            }
        }
        return null;
    }
}
