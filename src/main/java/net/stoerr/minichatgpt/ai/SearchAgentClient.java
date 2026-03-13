package net.stoerr.minichatgpt.ai;

/**
 * Abstraction for executing live web search tasks.
 */
public interface SearchAgentClient {
    boolean isConfigured();
    String search(String task);
}
