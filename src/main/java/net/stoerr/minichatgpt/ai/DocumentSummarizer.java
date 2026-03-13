package net.stoerr.minichatgpt.ai;

/**
 * Abstraction for generating concise summaries of document content.
 */
public interface DocumentSummarizer {
    String summarize(String text);
}
