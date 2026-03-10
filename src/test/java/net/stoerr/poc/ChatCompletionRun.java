package net.stoerr.poc;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;

public class ChatCompletionRun {

    public static void main(String[] args) {
        String apiKey = System.getenv("OPENAI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            System.err.println("Environment variable OPENAI_API_KEY is not set. Set it and retry.");
            System.exit(2);
        }

        String model = System.getenv().getOrDefault("OPENAI_MODEL", "gpt-4o-mini");
        String userMessage = args.length > 0 ? String.join(" ", args) : "Say hello concisely.";
        String baseUrl = System.getenv("OPENAI_BASE_URL");

        OpenAiApi.Builder apiBuilder = OpenAiApi.builder().apiKey(apiKey);
        if (baseUrl != null && !baseUrl.isBlank()) {
            apiBuilder.baseUrl(baseUrl);
        }
        OpenAiApi openAiApi = apiBuilder.build();

        OpenAiChatModel chatModel = OpenAiChatModel.builder()
                .openAiApi(openAiApi)
                .defaultOptions(OpenAiChatOptions.builder().model(model).build())
                .build();

        ChatClient chatClient = ChatClient.create(chatModel);

        String assistant = chatClient.prompt()
                .system("You are a helpful assistant.")
                .user(userMessage)
                .call()
                .content();

        if (assistant == null || assistant.isBlank()) {
            assistant = "(no response)";
        }

        System.out.println("Assistant: \n" + assistant);
    }
}
