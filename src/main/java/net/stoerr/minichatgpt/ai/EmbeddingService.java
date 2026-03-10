package net.stoerr.minichatgpt.ai;

import java.util.List;

public interface EmbeddingService {
    List<Double> embed(String text);
}
