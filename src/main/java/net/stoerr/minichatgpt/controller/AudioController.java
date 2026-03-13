package net.stoerr.minichatgpt.controller;

import java.io.IOException;
import net.stoerr.minichatgpt.dto.TextToSpeechRequestDto;
import net.stoerr.minichatgpt.dto.TranscriptResponseDto;
import net.stoerr.minichatgpt.service.AudioService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Exposes transcription and text-to-speech endpoints.
 */
@RestController
@Validated
public class AudioController {

    private final AudioService audioService;

    public AudioController(AudioService audioService) {
        this.audioService = audioService;
    }

    @PostMapping("/api/transcribe")
    public TranscriptResponseDto transcribe(
            @RequestParam("file") MultipartFile file,
            @RequestParam(name = "conversation_id", required = false) String conversationId
    ) throws IOException {
        String transcript = audioService.transcribe(
                conversationId,
                file.getBytes(),
                file.getOriginalFilename(),
                file.getContentType()
        );
        return new TranscriptResponseDto(transcript);
    }

    @PostMapping("/api/tts")
    public ResponseEntity<byte[]> tts(@RequestBody TextToSpeechRequestDto payload) {
        var result = audioService.synthesize(payload.text());
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(result.mimeType())).body(result.audioBytes());
    }
}
