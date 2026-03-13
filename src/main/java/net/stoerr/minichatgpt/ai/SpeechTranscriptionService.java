package net.stoerr.minichatgpt.ai;

/**
 * Abstraction for turning uploaded audio into text.
 */
public interface SpeechTranscriptionService {
    String transcribe(byte[] fileBytes, String filename, String mimeType, String prompt);
}
