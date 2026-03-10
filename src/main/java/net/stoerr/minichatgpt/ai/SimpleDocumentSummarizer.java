package net.stoerr.minichatgpt.ai;

import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class SimpleDocumentSummarizer implements DocumentSummarizer {

    @Override
    public String summarize(String text) {
        String normalized = text == null ? "" : text.strip();
        String snippet = normalized.replace('\n', ' ');
        if (snippet.length() > 20) {
            snippet = snippet.substring(0, 20);
        }
        return "LLM:" + snippet;
    }
}
