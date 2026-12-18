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
    private static final String DEFAULT_SEARCH_MODEL = "gpt-6-luna";
    private static final String DEFAULT_EMBEDDING_MODEL = "text-embedding-3-small";
    private static final String DEFAULT_TRANSCRIPTION_MODEL = "gpt-4o-transcribe";
    private static final String DEFAULT_TTS_MODEL = "gpt-4o-mini-tts";
    private static final String DEFAULT_TTS_VOICE = "alloy";
    private static final String DEFAULT_TTS_FORMAT = "wav";
    private static final String DEFAULT_ANTHROPIC_CHAT_MODEL = "claude-sonnet-5-5";
    private static final String DEFAULT_ANTHROPIC_BASE_URL = "https://api.anthropic.com";

    private final Server server = new Server();
    private final Auth auth = new Auth();
    private final Sync sync = new Sync();
    private final OpenAi openai = new OpenAi();
    private final Anthropic anthropic = new Anthropic();
    private final Logging logging = new Logging();
    private final CanvasHistory canvasHistory = new CanvasHistory();
    private String provider = "openai";

    public Server getServer() {
        return server;
    }

    public Logging getLogging() {
        return logging;
    }

    public CanvasHistory getCanvasHistory() {
        return canvasHistory;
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

    public Anthropic getAnthropic() {
        return anthropic;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider == null ? "openai" : provider;
    }

    /** True when the Anthropic OpenAI-compatible chat endpoint is selected as the chat provider. */
    public boolean useAnthropic() {
        return "anthropic".equalsIgnoreCase(provider.trim());
    }

    // ---- Active chat provider helpers ----
    // The chat chain (main chat, summarizer, advisor analysis) follows the selected provider;
    // embeddings, audio (STT/TTS) and web search always stay on OpenAI.

    public String chatApiKey() {
        return useAnthropic() ? anthropic.getApiKey() : openai.getApiKey();
    }

    public String chatBaseUrl() {
        return useAnthropic() ? anthropic.getBaseUrl() : openai.getBaseUrl();
    }

    public String chatModel() {
        return useAnthropic() ? anthropic.getChatModel() : openai.getChatModel();
    }

    public String chatReasoningEffort() {
        return useAnthropic() ? anthropic.getReasoningEffort() : openai.getReasoningEffort();
    }

    /** Chat-completions vs Responses API. Anthropic's compatible endpoint only supports chat completions. */
    public boolean chatUseResponsesApi() {
        return !useAnthropic() && openai.useResponsesApi();
    }

    /** Model used for document summarization; follows the selected chat provider. */
    public String chatSummarizerModel() {
        return useAnthropic() ? anthropic.getChatModel() : openai.getSummarizerModel();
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
        applyIfBlankOrDefault(config, "auth", "token", getAuth().getToken(), getAuth()::setToken, "");
        applyIfBlankOrDefault(config, "sync", "token", getSync().getToken(), getSync()::setToken, "");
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

        applyIfBlankOrDefault(config, "general", "provider", getProvider(), this::setProvider, "openai");
        applyIfBlankOrDefault(config, "anthropic", "provider", getProvider(), this::setProvider, "openai");
        applyIfBlankOrDefault(config, "openai", "provider", getProvider(), this::setProvider, "openai");

        Anthropic anthropic = getAnthropic();
        applyIfBlankOrDefault(config, "anthropic", "api_key", anthropic.getApiKey(), anthropic::setApiKey, "");
        applyIfBlankOrDefault(config, "anthropic", "base_url", anthropic.getBaseUrl(), anthropic::setBaseUrl, DEFAULT_ANTHROPIC_BASE_URL);
        applyIfBlankOrDefault(config, "anthropic", "model", anthropic.getChatModel(), anthropic::setChatModel, DEFAULT_ANTHROPIC_CHAT_MODEL);
        applyIfBlankOrDefault(config, "anthropic", "chat_model", anthropic.getChatModel(), anthropic::setChatModel, DEFAULT_ANTHROPIC_CHAT_MODEL);
        applyIfBlankOrDefault(config, "anthropic", "reasoning_effort", anthropic.getReasoningEffort(), anthropic::setReasoningEffort, "");

        Logging logging = getLogging();
        applyBool(config, "logging", "chat", logging::setChat);
        applyBool(config, "logging", "advisor", logging::setAdvisor);
        applyBool(config, "logging", "search", logging::setSearch);
        applyBool(config, "logging", "embedding", logging::setEmbedding);
    }

    /** Applies a boolean {@code [section] key = true/false} from the legacy config file. */
    private void applyBool(LegacyIniConfig config, String section, String key, java.util.function.Consumer<Boolean> setter) {
        if (!config.has(section, key)) {
            return;
        }
        setter.accept(Boolean.parseBoolean(config.get(section, key)));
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

    /**
     * Per-request-type booleans that, when {@code true}, write the request and response
     * payloads of that model call as a single JSON line to the application log.
     */
    /** Retention of canvas history entries; expired entries are purged when a chat is opened. */
    public static class CanvasHistory {
        /** Entries older than this many days are purged. */
        private int purgeAfterDays = 30;
        /** Purging only happens while the chat has more than this many canvas history entries. */
        private int purgeMinEntries = 50;

        public int getPurgeAfterDays() {
            return purgeAfterDays;
        }

        public void setPurgeAfterDays(int purgeAfterDays) {
            this.purgeAfterDays = purgeAfterDays;
        }

        public int getPurgeMinEntries() {
            return purgeMinEntries;
        }

        public void setPurgeMinEntries(int purgeMinEntries) {
            this.purgeMinEntries = purgeMinEntries;
        }
    }

    public static class Logging {
        private boolean chat;
        private boolean advisor;
        private boolean search;
        private boolean embedding;

        public boolean isChat() {
            return chat;
        }

        public void setChat(boolean chat) {
            this.chat = chat;
        }

        public boolean isAdvisor() {
            return advisor;
        }

        public void setAdvisor(boolean advisor) {
            this.advisor = advisor;
        }

        public boolean isSearch() {
            return search;
        }

        public void setSearch(boolean search) {
            this.search = search;
        }

        public boolean isEmbedding() {
            return embedding;
        }

        public void setEmbedding(boolean embedding) {
            this.embedding = embedding;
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
            boolean reasoning = isReasoningModel(chatModel);
            if (reasoning && "none".equalsIgnoreCase(reasoningEffort.trim())) {
                throw new IllegalArgumentException(chatModel + " does not support reasoning_effort=none; use low, medium, high, xhigh or max");
            }
            return switch (chatApi.trim().toLowerCase(Locale.ROOT)) {
                case "auto" -> reasoning;
                case "responses" -> true;
                case "chat-completions" -> {
                    if (reasoning) {
                        throw new IllegalArgumentException(chatModel + " requires chat_api=responses (or auto) for application tools");
                    }
                    yield false;
                }
                default -> throw new IllegalArgumentException("chat_api must be auto, responses or chat-completions");
            };
        }

        /**
         * Whether the model is a reasoning-capable model that needs the Responses API for function
         * tools with a reasoning effort. Covers the o1/o3/o4 families and gpt-5.2+/gpt-6.x models
         * (including solver variants like gpt-6.2-sol-healthcare and gpt-6-astra*).
         */
        private boolean isReasoningModel(String model) {
            String name = model.trim().toLowerCase(Locale.ROOT);
            return name.startsWith("o1") || name.startsWith("o3") || name.startsWith("o4")
                    || name.startsWith("gpt-5.2") || name.startsWith("gpt-6") || name.startsWith("gpt-6.");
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

    /** Chat provider configuration for Anthropic's OpenAI-compatible endpoint. */
    public static class Anthropic {
        private String apiKey = "";
        private String baseUrl = DEFAULT_ANTHROPIC_BASE_URL;
        private String chatModel = DEFAULT_ANTHROPIC_CHAT_MODEL;
        private String reasoningEffort = "";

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

        public void setReasoningEffort(String reasoningEffort) {
            this.reasoningEffort = reasoningEffort;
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
