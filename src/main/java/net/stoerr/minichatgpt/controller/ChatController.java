package net.stoerr.minichatgpt.controller;

import jakarta.validation.Valid;
import net.stoerr.minichatgpt.dto.ChatRequestDto;
import net.stoerr.minichatgpt.dto.ChatResponseDto;
import net.stoerr.minichatgpt.service.ChatService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes the main chat endpoint.
 */
@RestController
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping("/api/chat")
    public ChatResponseDto chat(@Valid @RequestBody ChatRequestDto request) {
        return chatService.chat(request);
    }
}
