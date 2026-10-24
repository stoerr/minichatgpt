package net.stoerr.minichatgpt.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Token usage reported by the OpenAI API for a single assistant generation.
 *
 * <p>The Responses API reports {@code input_tokens}/{@code output_tokens}/{@code total_tokens},
 * while the chat-completions API uses {@code prompt_tokens}/{@code completion_tokens}/{@code total_tokens}.
 * Both are mapped onto the prompt/completion/total fields below so callers see one shape.</p>
 *
 * @param promptTokens     tokens of the request (prompt / input)
 * @param completionTokens tokens of the response (completion / output)
 * @param totalTokens      total tokens for the request
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TokenUsage(
        @JsonProperty("prompt_tokens") Long promptTokens,
        @JsonProperty("completion_tokens") Long completionTokens,
        @JsonProperty("total_tokens") Long totalTokens
) {
    /** True when no token counts are present in the usage payload. */
    public boolean isEmpty() {
        return promptTokens == null && completionTokens == null && totalTokens == null;
    }

    /** Parses a {@code usage} object from the OpenAI Responses API into a {@code TokenUsage}. */
    public static TokenUsage fromResponsesUsage(JsonNode usage) {
        if (usage == null || usage.isMissingNode() || usage.isNull()) {
            return new TokenUsage(null, null, null);
        }
        Long prompt = longOrNull(usage.get("input_tokens"));
        Long completion = longOrNull(usage.get("output_tokens"));
        Long total = longOrNull(usage.get("total_tokens"));
        if (prompt == null) {
            prompt = longOrNull(usage.get("prompt_tokens"));
        }
        if (completion == null) {
            completion = longOrNull(usage.get("completion_tokens"));
        }
        if (total == null) {
            total = longOrNull(usage.get("total_tokens"));
        }
        return new TokenUsage(prompt, completion, total);
    }

    private static Long longOrNull(JsonNode node) {
        return (node == null || node.isMissingNode() || node.isNull() || !node.canConvertToLong()) ? null : node.asLong();
    }
}
