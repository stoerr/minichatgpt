package net.stoerr.minichatgpt.poc;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.lang.Nullable;
import org.springframework.ai.openai.OpenAI;
import org.springframework.ai.openai.OpenAIClient;
import org.springframework.ai.openai.chat.ChatCompletionRequest;
import org.springframework.ai.openai.chat.ChatMessage;
import org.springframework.ai.openai.chat.ChatCompletion;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.List;
import java.util.Map;

public class ChatCompletionRun {

    public static void main(String[] args) {
        String apiKey = System.getenv("OPENAI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            System.err.println("Environment variable OPENAI_API_KEY is not set. Set it and retry.");
            System.exit(2);
        }

        String model = System.getenv().getOrDefault("OPENAI_MODEL", "gpt-3.5-turbo");
        String userMessage = args.length > 0 ? String.join(" ", args) : "Say hello concisely.";

        // Prepare a minimal Spring context configured with the OpenAI API key
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        Map<String, Object> props = Map.of(
                "spring.ai.openai.api-key", apiKey
        );
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("envProps", props));
        ctx.register(AiConfig.class);
        ctx.refresh();

        try {
            OpenAIClient client = ctx.getBean(OpenAIClient.class);

            ChatCompletionRequest request = ChatCompletionRequest.builder()
                    .model(model)
                    .messages(List.of(
                            ChatMessage.system("You are a helpful assistant."),
                            ChatMessage.user(userMessage)
                    ))
                    .build();

            ChatCompletion completion = client.chat().create(request);
            String assistant = completion.getChoices().stream()
                    .map(c -> c.getMessage().getContent())
                    .findFirst().orElse("(no response)");

            System.out.println("Assistant: \n" + assistant);
        } finally {
            ctx.close();
        }
    }

    @Configuration
    static class AiConfig {
        @Bean
        public OpenAIClient openAIClient(@Nullable org.springframework.core.env.Environment env) {
            String key = env.getProperty("spring.ai.openai.api-key");
            if (key == null || key.isBlank()) {
                throw new IllegalStateException("OPENAI API key not configured");
            }
            return OpenAIClient.builder().apiKey(key).build();
        }
    }
}
