package net.stoerr.minichatgpt.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Writes optional request and response logs for model interactions, either as
 * per-call files ({@code model_log_dir}) or — when the matching {@code [logging]}
 * boolean is enabled — as a JSON line on the application log.
 */
@Service
public class ModelLoggingService {

    private static final Logger LOG = LoggerFactory.getLogger(ModelLoggingService.class);

    /** The kind of model request; maps to a {@code [logging]} boolean flag. */
    public enum Type {
        CHAT(MiniChatGptProperties.Logging::isChat),
        ADVISOR(MiniChatGptProperties.Logging::isAdvisor),
        SEARCH(MiniChatGptProperties.Logging::isSearch),
        EMBEDDING(MiniChatGptProperties.Logging::isEmbedding);

        private final java.util.function.Function<MiniChatGptProperties.Logging, Boolean> enabled;

        Type(java.util.function.Function<MiniChatGptProperties.Logging, Boolean> enabled) {
            this.enabled = enabled;
        }

        boolean enabled(MiniChatGptProperties properties) {
            return Boolean.TRUE.equals(enabled.apply(properties.getLogging()));
        }
    }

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

    /**
     * Writes {@code payload} as a single JSON line to the application log when the
     * {@code [logging]} flag for {@code type} is enabled. The caller is responsible
     * for providing a valid JSON payload (typically a {@code type}/{@code direction}
     * envelope with the request, response or error details).
     */
    public void logJson(Type type, String payload) {
        if (!type.enabled(properties)) {
            return;
        }
        LOG.info("{} {}", type.name(), payload);
    }
}
