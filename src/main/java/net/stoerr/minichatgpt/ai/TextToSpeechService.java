package net.stoerr.minichatgpt.ai;

/**
 * Abstraction for synthesizing speech audio from text.
 */
public interface TextToSpeechService {
    SpeechResult synthesize(String text);

    record SpeechResult(byte[] audioBytes, String mimeType) { }
}
