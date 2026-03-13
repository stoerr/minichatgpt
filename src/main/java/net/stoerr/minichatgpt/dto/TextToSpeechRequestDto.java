package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * DTO for text-to-speech requests.
 */
public record TextToSpeechRequestDto(@NotBlank @Size(max = 4096) String text) { }
