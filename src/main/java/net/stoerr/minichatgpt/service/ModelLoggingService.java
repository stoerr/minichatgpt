package net.stoerr.minichatgpt.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import org.springframework.stereotype.Service;

/**
 * Writes optional request and response logs for model interactions.
 */
@Service
public class ModelLoggingService {

    private final MiniChatGptProperties properties;

    public ModelLoggingService(MiniChatGptProperties properties) {
        this.properties = properties;
    }

    public void write(String filename, String payload) {
        Path directory = properties.getServer().getModelLogDir();
        if (directory == null) {
            return;
        }
        try {
            Files.createDirectories(directory);
            Files.writeString(directory.resolve(filename), payload);
        } catch (IOException ignored) {
            // Logging must not break request processing.
        }
    }
}
