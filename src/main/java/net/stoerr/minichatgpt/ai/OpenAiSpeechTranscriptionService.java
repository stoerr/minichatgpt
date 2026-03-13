package net.stoerr.minichatgpt.ai;

import org.springframework.ai.audio.transcription.AudioTranscriptionPrompt;
import org.springframework.ai.openai.OpenAiAudioTranscriptionModel;
import org.springframework.ai.openai.OpenAiAudioTranscriptionOptions;
import org.springframework.core.io.ByteArrayResource;

/**
 * OpenAI-backed speech transcription service.
 */
public class OpenAiSpeechTranscriptionService implements SpeechTranscriptionService {

    private final OpenAiAudioTranscriptionModel transcriptionModel;

    public OpenAiSpeechTranscriptionService(OpenAiAudioTranscriptionModel transcriptionModel) {
        this.transcriptionModel = transcriptionModel;
    }

    @Override
    public String transcribe(byte[] fileBytes, String filename, String mimeType, String prompt) {
        ByteArrayResource resource = new ByteArrayResource(fileBytes) {
            @Override
            public String getFilename() {
                return filename == null ? "audio.webm" : filename;
            }
        };
        OpenAiAudioTranscriptionOptions options = OpenAiAudioTranscriptionOptions.builder()
                .prompt(prompt)
                .build();
        var response = transcriptionModel.call(new AudioTranscriptionPrompt(resource, options));
        return response.getResult() == null ? "" : response.getResult().getOutput();
    }
}
