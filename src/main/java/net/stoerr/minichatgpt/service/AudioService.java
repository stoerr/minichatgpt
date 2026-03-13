package net.stoerr.minichatgpt.service;

import java.util.List;
import net.stoerr.minichatgpt.ai.SpeechTranscriptionService;
import net.stoerr.minichatgpt.ai.TextToSpeechService;
import net.stoerr.minichatgpt.model.MessageEntity;
import org.springframework.stereotype.Service;

/**
 * Coordinates transcription and text-to-speech operations.
 */
@Service
public class AudioService {

    private final SpeechTranscriptionService transcriptionService;
    private final TextToSpeechService textToSpeechService;
    private final ConversationService conversationService;

    public AudioService(
            SpeechTranscriptionService transcriptionService,
            TextToSpeechService textToSpeechService,
            ConversationService conversationService
    ) {
        this.transcriptionService = transcriptionService;
        this.textToSpeechService = textToSpeechService;
        this.conversationService = conversationService;
    }

    public String transcribe(String conversationId, byte[] bytes, String filename, String mimeType) {
        String prompt = "";
        if (conversationId != null && !conversationId.isBlank()) {
            List<MessageEntity> messages = conversationService.getConversationViewOrThrow(conversationId).activeMessages();
            if (!messages.isEmpty()) {
                prompt = messages.get(messages.size() - 1).getContent();
            }
        }
        return transcriptionService.transcribe(bytes, filename, mimeType, prompt);
    }

    public TextToSpeechService.SpeechResult synthesize(String text) {
        return textToSpeechService.synthesize(text);
    }
}
