package net.stoerr.minichatgpt.ai;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import net.stoerr.minichatgpt.dto.TokenUsage;

/**
 * Result of an assistant generation: the reply text plus the OpenAI token usage.
 *
 * @param text        the generated assistant reply
 * @param usage       token usage reported by the API ({@link TokenUsage#isEmpty()} when absent)
 * @param replayItems raw output items of the final round to resend in later turns (empty unless reasoning was returned)
 */
public record GenerationResult(String text, TokenUsage usage, List<JsonNode> replayItems) {

    public GenerationResult {
        replayItems = replayItems == null ? List.of() : List.copyOf(replayItems);
    }

    public GenerationResult(String text, TokenUsage usage) {
        this(text, usage, List.of());
    }
}
