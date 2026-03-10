package net.stoerr.minichatgpt.ai;

import java.util.List;
import org.springframework.ai.chat.prompt.Prompt;

public interface ChatClientFacade {
    String generateReply(Prompt prompt, List<Object> toolObjects);
}
