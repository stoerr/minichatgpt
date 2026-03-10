package net.stoerr.minichatgpt.ai;

import java.nio.charset.StandardCharsets;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class SimpleTextToSpeechService implements TextToSpeechService {

    @Override
    public SpeechResult synthesize(String text) {
        return new SpeechResult("stub audio".getBytes(StandardCharsets.UTF_8), "audio/wav");
    }
}
