package net.stoerr.minichatgpt.config;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "minichatgpt")
public class MiniChatGptProperties {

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
        private String chatModel = "gpt-4o-mini";
        private String summarizerModel = "gpt-4o-mini";
        private String searchModel = "gpt-4o-search-preview";
        private String embeddingModel = "text-embedding-3-small";
        private String transcriptionModel = "gpt-4o-transcribe";
        private String ttsModel = "gpt-4o-mini-tts";
        private String ttsVoice = "alloy";
        private String ttsFormat = "wav";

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
}
