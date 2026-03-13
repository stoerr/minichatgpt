package net.stoerr.minichatgpt.ai;

import org.springframework.ai.audio.tts.TextToSpeechPrompt;
import org.springframework.ai.openai.OpenAiAudioSpeechModel;

/**
 * OpenAI-backed text-to-speech service.
 */
public class OpenAiTextToSpeechService implements TextToSpeechService {

    private final OpenAiAudioSpeechModel speechModel;
    private final String format;

    public OpenAiTextToSpeechService(OpenAiAudioSpeechModel speechModel, String format) {
        this.speechModel = speechModel;
        this.format = format == null || format.isBlank() ? "wav" : format;
    }

    @Override
    public SpeechResult synthesize(String text) {
        var response = speechModel.call(new TextToSpeechPrompt(text));
        return new SpeechResult(response.getResult().getOutput(), mimeType(format));
    }

    private String mimeType(String fmt) {
        return switch (fmt.toLowerCase()) {
            case "mp3" -> "audio/mpeg";
            case "opus" -> "audio/opus";
            case "aac" -> "audio/aac";
            case "flac" -> "audio/flac";
            case "wav" -> "audio/wav";
            default -> "application/octet-stream";
        };
    }
}
