package net.stoerr.minichatgpt.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record MessageMetadata(List<SearchToolRun> searchToolRuns) {

    public static MessageMetadata empty() {
        return new MessageMetadata(List.of());
    }

    @SuppressWarnings("unchecked")
    public static MessageMetadata fromMap(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return empty();
        }
        Object rawSearchRuns = metadata.get("search_tool_runs");
        if (!(rawSearchRuns instanceof List<?> rawList)) {
            return empty();
        }
        List<SearchToolRun> runs = rawList.stream()
                .filter(Map.class::isInstance)
                .map(Map.class::cast)
                .map(item -> new SearchToolRun(
                        String.valueOf(item.getOrDefault("search_task", "")),
                        String.valueOf(item.getOrDefault("answer", ""))
                ))
                .toList();
        return new MessageMetadata(runs);
    }

    public Map<String, Object> toMap() {
        if (searchToolRuns == null || searchToolRuns.isEmpty()) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("search_tool_runs", searchToolRuns.stream().map(SearchToolRun::toMap).toList());
        return metadata;
    }
}
