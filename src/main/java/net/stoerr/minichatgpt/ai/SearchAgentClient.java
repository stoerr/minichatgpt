package net.stoerr.minichatgpt.ai;

public interface SearchAgentClient {
    boolean isConfigured();
    String search(String task);
}
