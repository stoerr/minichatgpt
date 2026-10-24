package net.stoerr.minichatgpt.ai;

import net.stoerr.minichatgpt.dto.TokenUsage;

/**
 * Result of an assistant generation: the reply text plus the OpenAI token usage.
 *
 * @param text  the generated assistant reply
 * @param usage token usage reported by the API ({@link TokenUsage#isEmpty()} when absent)
 */
public record GenerationResult(String text, TokenUsage usage) {
}
