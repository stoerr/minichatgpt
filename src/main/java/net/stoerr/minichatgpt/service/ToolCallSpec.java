package net.stoerr.minichatgpt.service;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ToolCallSpec(String id, String type, ToolFunctionSpec function) {

    public static ToolCallSpec of(String id, String name, String arguments) {
        return new ToolCallSpec(id, "function", new ToolFunctionSpec(name, arguments));
    }
    public record ToolFunctionSpec(String name, @JsonProperty("arguments") String arguments) { }
}
