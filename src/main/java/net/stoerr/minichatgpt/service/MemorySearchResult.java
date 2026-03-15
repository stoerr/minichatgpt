package net.stoerr.minichatgpt.service;

import com.fasterxml.jackson.annotation.JsonProperty;

public record MemorySearchResult(
        String id,
        String scope,
        @JsonProperty("project_id") String projectId,
        double score,
        String summary,
        String content,
        @JsonProperty("updated_at") String updatedAt
) { }
