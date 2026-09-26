package net.stoerr.minichatgpt.config;

import jakarta.annotation.PostConstruct;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * Binds the application configuration properties, including legacy config file support.
 */
@ConfigurationProperties(prefix = "minichatgpt")
public class MiniChatGptProperties {

    private static final String DEFAULT_CHAT_MODEL = "gpt-4o-mini";
    private static final String DEFAULT_SUMMARIZER_MODEL = "gpt-4o-mini";
    private static final String DEFAULT_SEARCH_MODEL = "gpt-4o-search-preview";
    private static final String DEFAULT_EMBEDDING_MODEL = "text-embedding-3-small";
    private static final String DEFAULT_TRANSCRIPTION_MODEL = "gpt-4o-transcribe";
    private static final String DEFAULT_TTS_MODEL = "gpt-4o-mini-tts";
    private static final String DEFAULT_TTS_VOICE = "alloy";
    private static final String DEFAULT_TTS_FORMAT = "wav";

    private final Server server = new Server();
    private final Auth auth = new Auth();
    private final Sync sync = new Sync();
    private final OpenAi openai = new OpenAi();

    public Server getServer() {
        return server;
    }

    public Auth getAuth() {
        return auth;
    }

    public Sync getSync() {
        return sync;
    }

    public OpenAi getOpenai() {
        return openai;
    }

    @PostConstruct
    void loadLegacyConfigFile() {
        Path configPath = resolveLegacyConfigPath();
        if (!Files.isRegularFile(configPath)) {
            return;
        }
        LegacyIniConfig config = LegacyIniConfig.load(configPath);
        applyOpenAiConfig(config);
    }

    Path resolveLegacyConfigPath() {
        String configured = System.getenv("MINICHATGPT_CONF");
        if (StringUtils.hasText(configured)) {
            return Path.of(configured);
        }
        return Path.of("minichatgpt.conf");
    }

    private void applyOpenAiConfig(LegacyIniConfig config) {
        OpenAi section = getOpenai();
        applyIfBlankOrDefault(config, "openai", "api_key", section.getApiKey(), section::setApiKey, "");
        applyIfBlankOrDefault(config, "openai", "base_url", section.getBaseUrl(), section::setBaseUrl, "");
        applyIfBlankOrDefault(config, "openai", "model", section.getChatModel(), section::setChatModel, DEFAULT_CHAT_MODEL);
        applyIfBlankOrDefault(config, "openai", "chat_model", section.getChatModel(), section::setChatModel, DEFAULT_CHAT_MODEL);
        applyIfBlankOrDefault(config, "openai", "reasoning_effort", section.getReasoningEffort(), section::setReasoningEffort, "");
        applyIfBlankOrDefault(config, "openai", "chat_api", section.getChatApi(), section::setChatApi, "auto");
        applyIfBlankOrDefault(config, "openai", "summarizer_model", section.getSummarizerModel(), section::setSummarizerModel, DEFAULT_SUMMARIZER_MODEL);
        applyIfBlankOrDefault(config, "openai", "search_model", section.getSearchModel(), section::setSearchModel, DEFAULT_SEARCH_MODEL);
        applyIfBlankOrDefault(config, "openai", "embedding_model", section.getEmbeddingModel(), section::setEmbeddingModel, DEFAULT_EMBEDDING_MODEL);
        applyIfBlankOrDefault(config, "openai", "transcription_model", section.getTranscriptionModel(), section::setTranscriptionModel, DEFAULT_TRANSCRIPTION_MODEL);
        applyIfBlankOrDefault(config, "openai", "tts_model", section.getTtsModel(), section::setTtsModel, DEFAULT_TTS_MODEL);
        applyIfBlankOrDefault(config, "openai", "tts_voice", section.getTtsVoice(), section::setTtsVoice, DEFAULT_TTS_VOICE);
        applyIfBlankOrDefault(config, "openai", "tts_format", section.getTtsFormat(), section::setTtsFormat, DEFAULT_TTS_FORMAT);
    }

    private void applyIfBlankOrDefault(
            LegacyIniConfig config,
            String section,
            String key,
            String currentValue,
            java.util.function.Consumer<String> setter,
            String defaultValue
    ) {
        if (!config.has(section, key)) {
            return;
        }
        if (!isBlankOrDefault(currentValue, defaultValue)) {
            return;
        }
        setter.accept(config.get(section, key));
    }

    private boolean isBlankOrDefault(String value, String defaultValue) {
        if (!StringUtils.hasText(value)) {
            return true;
        }
        return value.trim().equals(defaultValue);
    }

    public static class Server {
        private Path staticDir = Path.of("./static");
        private Path requestLogDir;
        private Path modelLogDir;

        public Path getStaticDir() {
            return staticDir;
        }

        public void setStaticDir(Path staticDir) {
            this.staticDir = staticDir;
        }

        public Path getRequestLogDir() {
            return requestLogDir;
        }

        public void setRequestLogDir(Path requestLogDir) {
            this.requestLogDir = requestLogDir;
        }

        public Path getModelLogDir() {
            return modelLogDir;
        }

        public void setModelLogDir(Path modelLogDir) {
            this.modelLogDir = modelLogDir;
        }
    }

    public static class Auth {
        private String token = "";

        public String getToken() {
            return token;
        }

        public void setToken(String token) {
            this.token = token;
        }
    }

    public static class Sync {
        private String token = "";
        private long maxFileBytes = 1_048_576L;

        public String getToken() {
            return token;
        }

        public void setToken(String token) {
            this.token = token;
        }

        public long getMaxFileBytes() {
            return maxFileBytes;
        }

        public void setMaxFileBytes(long maxFileBytes) {
            this.maxFileBytes = maxFileBytes;
        }
    }

    public static class OpenAi {
        private String apiKey = "";
        private String baseUrl = "";
        private String chatModel = DEFAULT_CHAT_MODEL;
        private String reasoningEffort = "";
        private String chatApi = "auto";
        private String summarizerModel = DEFAULT_SUMMARIZER_MODEL;
        private String searchModel = DEFAULT_SEARCH_MODEL;
        private String embeddingModel = DEFAULT_EMBEDDING_MODEL;
        private String transcriptionModel = DEFAULT_TRANSCRIPTION_MODEL;
        private String ttsModel = DEFAULT_TTS_MODEL;
        private String ttsVoice = DEFAULT_TTS_VOICE;
        private String ttsFormat = DEFAULT_TTS_FORMAT;

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getChatModel() {
            return chatModel;
        }

        public void setChatModel(String chatModel) {
            this.chatModel = chatModel;
        }

        public String getReasoningEffort() {
            return reasoningEffort;
        }

        public String getChatApi() {
            return chatApi;
        }

        public void setChatApi(String chatApi) {
            this.chatApi = chatApi;
        }

        public boolean useResponsesApi() {
            boolean astra = "gpt-6-astra".equals(chatModel) || chatModel.startsWith("gpt-6-astra-");
            if (astra && "none".equalsIgnoreCase(reasoningEffort.trim())) {
                throw new IllegalArgumentException("gpt-6-astra does not support reasoning_effort=none; use low, medium, high, xhigh or max");
            }
            return switch (chatApi.trim().toLowerCase(Locale.ROOT)) {
                case "auto" -> astra;
                case "responses" -> true;
                case "chat-completions" -> {
                    if (astra) {
                        throw new IllegalArgumentException("gpt-6-astra requires chat_api=responses (or auto) for application tools");
                    }
                    yield false;
                }
                default -> throw new IllegalArgumentException("chat_api must be auto, responses or chat-completions");
            };
        }

        public void setReasoningEffort(String reasoningEffort) {
            this.reasoningEffort = reasoningEffort;
        }

        public String getSummarizerModel() {
            return summarizerModel;
        }

        public void setSummarizerModel(String summarizerModel) {
            this.summarizerModel = summarizerModel;
        }

        public String getSearchModel() {
            return searchModel;
        }

        public void setSearchModel(String searchModel) {
            this.searchModel = searchModel;
        }

        public String getEmbeddingModel() {
            return embeddingModel;
        }

        public void setEmbeddingModel(String embeddingModel) {
            this.embeddingModel = embeddingModel;
        }

        public String getTranscriptionModel() {
            return transcriptionModel;
        }

        public void setTranscriptionModel(String transcriptionModel) {
            this.transcriptionModel = transcriptionModel;
        }

        public String getTtsModel() {
            return ttsModel;
        }

        public void setTtsModel(String ttsModel) {
            this.ttsModel = ttsModel;
        }

        public String getTtsVoice() {
            return ttsVoice;
        }

        public void setTtsVoice(String ttsVoice) {
            this.ttsVoice = ttsVoice;
        }

        public String getTtsFormat() {
            return ttsFormat;
        }

        public void setTtsFormat(String ttsFormat) {
            this.ttsFormat = ttsFormat;
        }
    }

    static final class LegacyIniConfig {

        private final java.util.Map<String, java.util.Map<String, String>> sections = new java.util.LinkedHashMap<>();

        static LegacyIniConfig load(Path path) {
            LegacyIniConfig config = new LegacyIniConfig();
            try {
                String currentSection = "";
                for (String rawLine : Files.readAllLines(path)) {
                    String line = rawLine.trim();
                    if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                        continue;
                    }
                    if (line.startsWith("[") && line.endsWith("]")) {
                        currentSection = normalize(line.substring(1, line.length() - 1));
                        config.sections.computeIfAbsent(currentSection, ignored -> new java.util.LinkedHashMap<>());
                        continue;
                    }
                    int separator = line.indexOf('=');
                    if (separator < 0) {
                        continue;
                    }
                    String key = normalize(line.substring(0, separator));
                    String value = line.substring(separator + 1).trim();
                    config.sections
                            .computeIfAbsent(currentSection, ignored -> new java.util.LinkedHashMap<>())
                            .put(key, value);
                }
                return config;
            } catch (java.io.IOException exception) {
                throw new IllegalStateException("Cannot read legacy config file " + path, exception);
            }
        }

        boolean has(String section, String key) {
            return sections.containsKey(normalize(section)) && sections.get(normalize(section)).containsKey(normalize(key));
        }

        String get(String section, String key) {
            return sections.get(normalize(section)).get(normalize(key));
        }

        private static String normalize(String value) {
            return value.trim().toLowerCase(Locale.ROOT);
        }
    }
}
