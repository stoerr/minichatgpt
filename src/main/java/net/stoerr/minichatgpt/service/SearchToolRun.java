package net.stoerr.minichatgpt.service;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Recorded invocation of the search tool and its answer.
 */
public record SearchToolRun(@JsonProperty("search_task") String searchTask, String answer) { }
