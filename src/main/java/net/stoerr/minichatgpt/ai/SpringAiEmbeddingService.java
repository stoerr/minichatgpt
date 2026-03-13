package net.stoerr.minichatgpt.ai;

import java.util.List;
import org.springframework.ai.openai.OpenAiEmbeddingModel;

/**
 * Spring AI implementation of the embedding service.
 */
public class SpringAiEmbeddingService implements EmbeddingService {

    private final OpenAiEmbeddingModel embeddingModel;

    public SpringAiEmbeddingService(OpenAiEmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    @Override
    public List<Double> embed(String text) {
        float[] embedding = embeddingModel.embed(text == null ? "" : text);
        java.util.List<Double> values = new java.util.ArrayList<>(embedding.length);
        for (float value : embedding) {
            values.add((double) value);
        }
        return values;
    }
}
