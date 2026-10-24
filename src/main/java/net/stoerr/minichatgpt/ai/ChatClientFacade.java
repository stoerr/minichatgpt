package net.stoerr.minichatgpt.ai;

import java.util.List;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * Abstraction for generating assistant replies from a prompt and tool set.
 */
public interface ChatClientFacade {
    GenerationResult generateReply(Prompt prompt, List<Object> toolObjects);
}
