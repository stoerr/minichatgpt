package net.stoerr.minichatgpt.ai;

public interface SpeechTranscriptionService {
    String transcribe(byte[] fileBytes, String filename, String mimeType, String prompt);
}
