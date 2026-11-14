package net.stoerr.minichatgpt.ai;

import java.util.List;
import net.stoerr.minichatgpt.service.JsonSupport;
import net.stoerr.minichatgpt.service.ModelLoggingService;
import org.springframework.ai.openai.OpenAiEmbeddingModel;

/**
 * Spring AI implementation of the embedding service.
 */
public class SpringAiEmbeddingService implements EmbeddingService {

    private final OpenAiEmbeddingModel embeddingModel;
    private final ModelLoggingService modelLoggingService;

    public SpringAiEmbeddingService(OpenAiEmbeddingModel embeddingModel, ModelLoggingService modelLoggingService) {
        this.embeddingModel = embeddingModel;
        this.modelLoggingService = modelLoggingService;
    }

    @Override
    public List<Double> embed(String text) {
        String input = text == null ? "" : text;
        try {
            float[] embedding = embeddingModel.embed(input);
            List<Double> values = new java.util.ArrayList<>(embedding.length);
            for (float value : embedding) {
                values.add((double) value);
            }
            modelLoggingService.logJson(ModelLoggingService.Type.EMBEDDING, JsonSupport.write(java.util.Map.of(
                    "direction", "response",
                    "text", input,
                    "dimensions", values.size()
            )));
            return values;
        } catch (RuntimeException exception) {
            modelLoggingService.logJson(ModelLoggingService.Type.EMBEDDING, JsonSupport.write(java.util.Map.of(
                    "direction", "error",
                    "text", input,
                    "error", exception.getClass().getName(),
                    "message", String.valueOf(exception.getMessage())
            )));
            throw exception;
        }
    }
}
