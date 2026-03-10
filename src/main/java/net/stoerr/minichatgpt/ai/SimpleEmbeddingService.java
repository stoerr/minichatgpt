package net.stoerr.minichatgpt.ai;

import java.util.List;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class SimpleEmbeddingService implements EmbeddingService {

    @Override
    public List<Double> embed(String text) {
        int base = Math.max(1, text == null ? 0 : text.length());
        return List.of((double) ((base % 5) + 1), (double) ((base % 7) + 1), (double) ((base % 11) + 1));
    }
}
