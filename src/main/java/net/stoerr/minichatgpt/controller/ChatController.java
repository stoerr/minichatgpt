package net.stoerr.minichatgpt.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.stoerr.minichatgpt.dto.ChatRequestDto;
import net.stoerr.minichatgpt.dto.ChatResponseDto;
import net.stoerr.minichatgpt.dto.ConversationTitleDto;
import net.stoerr.minichatgpt.service.ChatService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * Exposes the main chat endpoint.
 *
 * <p>Long answers can sit idle for minutes while the model works, and intermediaries (proxies,
 * load balancers, OS/network stacks) may drop such a silent connection. If the reply is not ready
 * after {@link #KEEPALIVE_INTERVAL}, the response switches to streaming: a single space is written
 * every interval until the JSON body follows. JSON parsers ignore leading whitespace, so the
 * client sees the same payload.
 */
@RestController
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    static final Duration KEEPALIVE_INTERVAL = Duration.ofSeconds(15);

    private final ChatService chatService;
    private final ObjectMapper objectMapper;
    private final Executor chatExecutor;

    public ChatController(ChatService chatService, ObjectMapper objectMapper, Executor chatExecutor) {
        this.chatService = chatService;
        this.objectMapper = objectMapper;
        this.chatExecutor = chatExecutor;
    }

    /**
     * Returns the {@link ChatResponseDto} directly when it is ready within {@link #KEEPALIVE_INTERVAL},
     * otherwise a {@link StreamingResponseBody} that sends keepalive whitespace before the JSON.
     */
    @PostMapping("/api/conversations/{conversationId}/regenerate-title")
    public ConversationTitleDto regenerateTitle(@PathVariable String conversationId) {
        return chatService.regenerateTitle(conversationId);
    }

    @PostMapping("/api/chat")
    public Object chat(@Valid @RequestBody ChatRequestDto request) {
        CompletableFuture<ChatResponseDto> reply =
                CompletableFuture.supplyAsync(() -> chatService.chat(request), chatExecutor);
        try {
            return reply.get(KEEPALIVE_INTERVAL.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return keepaliveBody(reply);
        } catch (ExecutionException e) {
            throw rethrow(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for chat reply", e);
        }
    }

    private StreamingResponseBody keepaliveBody(CompletableFuture<ChatResponseDto> reply) {
        return out -> {
            while (true) {
                try {
                    ChatResponseDto dto = reply.get(KEEPALIVE_INTERVAL.toMillis(), TimeUnit.MILLISECONDS);
                    objectMapper.writeValue(out, dto);
                    return;
                } catch (TimeoutException e) {
                    out.write(' ');
                    out.flush();
                } catch (ExecutionException e) {
                    // Status and headers are already sent, so the error cannot be mapped to a status code.
                    log.error("Chat reply failed after keepalive started", e.getCause());
                    throw new IOException("Chat reply failed", e.getCause());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while waiting for chat reply", e);
                }
            }
        };
    }

    private static RuntimeException rethrow(Throwable cause) {
        if (cause instanceof RuntimeException runtime) {
            return runtime;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        return new IllegalStateException("Chat reply failed", cause);
    }
}
