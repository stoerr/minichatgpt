package net.stoerr.minichatgpt.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class EchoChatClient implements ChatClientFacade {

    @Override
    public String generateReply(
            List<Map<String, Object>> messages,
            List<Map<String, Object>> tools,
            BiFunction<String, Map<String, Object>, String> toolExecutor
    ) {
        if (messages == null || messages.isEmpty()) {
            return "";
        }
        Object content = messages.get(messages.size() - 1).get("content");
        String prompt = content == null ? "" : String.valueOf(content);
        if (toolExecutor != null && tools != null && !tools.isEmpty()) {
            String normalized = prompt.toLowerCase(Locale.ROOT);
            boolean forceToolUsage = normalized.contains("use_tools");
            List<Map<String, Object>> selected = new ArrayList<>();
            for (Map<String, Object> tool : tools) {
                Map<String, Object> function = castMap(tool.get("function"));
                String name = String.valueOf(function.get("name"));
                if (forceToolUsage || normalized.contains("document context") && "search_documentstore".equals(name) || "ask_search_agent".equals(name)) {
                    selected.add(tool);
                }
            }
            if (!selected.isEmpty()) {
                List<String> outputs = new ArrayList<>();
                for (Map<String, Object> tool : selected) {
                    Map<String, Object> function = castMap(tool.get("function"));
                    String name = String.valueOf(function.get("name"));
                    Map<String, Object> arguments = switch (name) {
                        case "ask_search_agent" -> Map.of("search_task", prompt);
                        case "search_documentstore" -> Map.of("query", prompt, "top_k", 5);
                        default -> Map.of("query", prompt);
                    };
                    outputs.add(toolExecutor.apply(name, arguments));
                }
                return String.join(" | ", outputs);
            }
        }
        return "echo: " + prompt;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }
}
