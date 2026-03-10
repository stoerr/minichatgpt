package net.stoerr.minichatgpt.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import org.springframework.stereotype.Service;

@Service
public class RequestLoggingService {

    private final MiniChatGptProperties properties;

    public RequestLoggingService(MiniChatGptProperties properties) {
        this.properties = properties;
    }

    public void write(String filename, String payload) {
        Path directory = properties.getServer().getRequestLogDir();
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
