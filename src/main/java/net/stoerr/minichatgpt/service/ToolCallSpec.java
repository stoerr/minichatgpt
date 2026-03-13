package net.stoerr.minichatgpt.service;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Typed representation of a persisted assistant tool call.
 */
public record ToolCallSpec(String id, String type, ToolFunctionSpec function) {

    public static ToolCallSpec of(String id, String name, String arguments) {
        return new ToolCallSpec(id, "function", new ToolFunctionSpec(name, arguments));
    }
    public record ToolFunctionSpec(String name, @JsonProperty("arguments") String arguments) { }
}
