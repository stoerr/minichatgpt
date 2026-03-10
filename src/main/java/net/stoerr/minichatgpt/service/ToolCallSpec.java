package net.stoerr.minichatgpt.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record ToolCallSpec(String id, String type, ToolFunctionSpec function) {

    public static ToolCallSpec of(String id, String name, String arguments) {
        return new ToolCallSpec(id, "function", new ToolFunctionSpec(name, arguments));
    }

    @SuppressWarnings("unchecked")
    public static ToolCallSpec fromMap(Map<String, Object> value) {
        Map<String, Object> function = value.get("function") instanceof Map<?, ?> rawFunction
                ? (Map<String, Object>) rawFunction
                : Map.of();
        return new ToolCallSpec(
                String.valueOf(value.getOrDefault("id", "")),
                String.valueOf(value.getOrDefault("type", "function")),
                new ToolFunctionSpec(
                        String.valueOf(function.getOrDefault("name", "")),
                        String.valueOf(function.getOrDefault("arguments", ""))
                )
        );
    }

    public static List<ToolCallSpec> fromMaps(List<Map<String, Object>> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream().map(ToolCallSpec::fromMap).toList();
    }

    public Map<String, Object> toMap() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("id", id);
        value.put("type", type);
        value.put("function", function.toMap());
        return value;
    }

    public record ToolFunctionSpec(String name, String arguments) {
        public Map<String, Object> toMap() {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("name", name);
            value.put("arguments", arguments);
            return value;
        }
    }
}
