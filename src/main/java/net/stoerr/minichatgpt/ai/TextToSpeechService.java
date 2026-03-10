package net.stoerr.minichatgpt.ai;

public interface TextToSpeechService {
    SpeechResult synthesize(String text);

    record SpeechResult(byte[] audioBytes, String mimeType) { }
}
