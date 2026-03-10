package net.stoerr.minichatgpt.service;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SearchToolRun(@JsonProperty("search_task") String searchTask, String answer) { }
