package net.stoerr.minichatgpt.ai;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

public interface ChatClientFacade {
    String generateReply(
            List<Map<String, Object>> messages,
            List<Map<String, Object>> tools,
            BiFunction<String, Map<String, Object>, String> toolExecutor
    );
}
