package net.stoerr.minichatgpt.service;

import java.util.Arrays;
import org.springframework.stereotype.Service;

/**
 * Generates default conversation titles from the first user message.
 */
@Service
public class TitleGenerationService {

    public String titleFor(String message) {
        String firstLine = message == null ? "" : message.strip();
        if (firstLine.contains("\n")) {
            firstLine = firstLine.substring(0, firstLine.indexOf('\n'));
        }
        String[] words = firstLine.split("\\s+");
        return Arrays.stream(words).filter(word -> !word.isBlank()).limit(5).reduce((a, b) -> a + " " + b).orElse("Untitled conversation");
    }
}
