from __future__ import annotations

from dataclasses import dataclass
from io import BytesIO
from typing import Protocol, Sequence

try:
    from openai import OpenAI
except ImportError:  # pragma: no cover - handled via dependency declaration
    OpenAI = None  # type: ignore

from .config import AppConfig

_AUDIO_MIME_TYPES = {
    "mp3": "audio/mpeg",
    "aac": "audio/aac",
    "flac": "audio/flac",
    "opus": "audio/opus",
    "pcm": "audio/wave",
    "wav": "audio/wav",
}


class ChatModel(Protocol):
    def generate_reply(self, messages: Sequence[dict]) -> str: ...


@dataclass
class OpenAIChatModel:
    api_key: str
    model: str
    temperature: float

    def __post_init__(self) -> None:
        if OpenAI is None:
            raise RuntimeError("openai package is required but not installed")
        self._client = OpenAI(api_key=self.api_key)

    def generate_reply(self, messages: Sequence[dict]) -> str:
        response = self._client.chat.completions.create(
            model=self.model,
            temperature=self.temperature,
            messages=[{"role": msg["role"], "content": msg["content"]} for msg in messages],
        )
        return response.choices[0].message.content or ""


class EchoChatModel:
    """Offline fallback when no OpenAI API key is provided."""

    def generate_reply(self, messages: Sequence[dict]) -> str:
        if not messages:
            return "Hello! Add a message to begin the chat."
        content = messages[-1]["content"]
        return f"(offline) You said: {content}"


def build_chat_model(config: AppConfig) -> ChatModel:
    if config.openai.api_key:
        return OpenAIChatModel(
            api_key=config.openai.api_key,
            model=config.openai.model,
            temperature=config.openai.temperature,
        )
    return EchoChatModel()


def transcribe_audio(
    config: AppConfig,
    file_bytes: bytes,
    filename: str,
    mime_type: str,
    prompt: str,
) -> str:
    if OpenAI is None:
        raise RuntimeError("openai package is required but not installed")
    if not config.openai.api_key:
        raise RuntimeError("Set OPENAI api_key in configuration for speech to text")
    if not file_bytes:
        raise RuntimeError("Audio payload is empty")

    client = OpenAI(api_key=config.openai.api_key)
    buffer = BytesIO(file_bytes)
    buffer.name = filename or "audio.webm"

    transcription = client.audio.transcriptions.create(
        model="gpt-4o-transcribe",
        file=buffer,
        prompt=prompt or None,
    )
    return transcription.text.strip()


def synthesize_speech(config: AppConfig, text: str) -> tuple[bytes, str]:
    if OpenAI is None:
        raise RuntimeError("openai package is required but not installed")
    if not config.openai.api_key:
        raise RuntimeError("Set OPENAI api_key in configuration for text to speech")
    normalized = (text or "").strip()
    if not normalized:
        raise RuntimeError("Text to synthesize cannot be empty")
    client = OpenAI(api_key=config.openai.api_key)
    response_format = (config.openai.tts_format or "mp3").lower()
    voice = config.openai.tts_voice or "alloy"
    speech = client.audio.speech.create(
        model="gpt-4o-mini-tts",
        voice=voice,
        input=normalized,
        response_format=response_format,
    )
    audio_bytes = speech.read()
    if not audio_bytes:
        raise RuntimeError("No audio returned from OpenAI TTS")
    mime_type = _AUDIO_MIME_TYPES.get(response_format, "application/octet-stream")
    return audio_bytes, mime_type


__all__ = [
    "ChatModel",
    "build_chat_model",
    "OpenAIChatModel",
    "EchoChatModel",
    "transcribe_audio",
    "synthesize_speech",
]
