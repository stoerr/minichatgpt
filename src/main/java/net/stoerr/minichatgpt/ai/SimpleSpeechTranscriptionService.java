package net.stoerr.minichatgpt.ai;

import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class SimpleSpeechTranscriptionService implements SpeechTranscriptionService {

    @Override
    public String transcribe(byte[] fileBytes, String filename, String mimeType, String prompt) {
        return "stub transcript";
    }
}
