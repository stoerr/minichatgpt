package net.stoerr.minichatgpt.service;

import java.util.LinkedHashMap;
import java.util.Map;

public record SearchToolRun(String searchTask, String answer) {
    public Map<String, Object> toMap() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("search_task", searchTask);
        value.put("answer", answer);
        return value;
    }
}
