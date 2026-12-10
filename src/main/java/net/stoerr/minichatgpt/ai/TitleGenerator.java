package net.stoerr.minichatgpt.ai;

/**
 * Abstraction for generating a chat title from the first exchange.
 */
public interface TitleGenerator {
    /**
     * @return a short title, or {@code null} if no usable title could be generated.
     */
    String generateTitle(String userMessage, String assistantReply);
}
