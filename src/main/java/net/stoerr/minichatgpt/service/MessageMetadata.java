package net.stoerr.minichatgpt.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Typed metadata stored alongside conversation messages.
 */
public record MessageMetadata(@JsonProperty("search_tool_runs") List<SearchToolRun> searchToolRuns) {

    public static MessageMetadata empty() {
        return new MessageMetadata(List.of());
    }
}
