package net.stoerr.minichatgpt.ai;

import java.util.List;

/**
 * Abstraction for generating vector embeddings from text.
 */
public interface EmbeddingService {
    List<Double> embed(String text);
}
