from __future__ import annotations

import json
import logging
import os
from dataclasses import dataclass
from io import BytesIO
from typing import Callable, Protocol, Sequence

try:
    from openai import OpenAI
except ImportError:  # pragma: no cover - handled via dependency declaration
    OpenAI = None  # type: ignore

from .config import AppConfig


logger = logging.getLogger(__name__)
_LOG_MODEL_REQUESTS = os.getenv("MINICHATGPT_LOG_MODEL_REQUESTS", "").lower() in {
    "1",
    "true",
    "yes",
    "on",
}
if _LOG_MODEL_REQUESTS:
    logger.setLevel(logging.INFO)
    if not logger.handlers:
        handler = logging.StreamHandler()
        handler.setLevel(logging.INFO)
        handler.setFormatter(logging.Formatter("%(levelname)s %(name)s: %(message)s"))
        logger.addHandler(handler)
    logger.propagate = False

_AUDIO_MIME_TYPES = {
    "mp3": "audio/mpeg",
    "aac": "audio/aac",
    "flac": "audio/flac",
    "opus": "audio/opus",
    "pcm": "audio/wave",
    "wav": "audio/wav",
}


ToolExecutor = Callable[[str, dict], str]


class EmbeddingClient(Protocol):
    def embed(self, text: str) -> list[float]: ...


class ChatModel(Protocol):
    def generate_reply(
        self,
        messages: Sequence[dict],
        *,
        tools: Sequence[dict] | None = None,
        tool_executor: ToolExecutor | None = None,
    ) -> str: ...


class DocumentSummarizer(Protocol):
    def summarize(self, text: str) -> str: ...


@dataclass
class OpenAIChatModel:
    api_key: str
    model: str

    def __post_init__(self) -> None:
        if OpenAI is None:
            raise RuntimeError("openai package is required but not installed")
        self._client = OpenAI(api_key=self.api_key)

    def generate_reply(
        self,
        messages: Sequence[dict],
        *,
        tools: Sequence[dict] | None = None,
        tool_executor: ToolExecutor | None = None,
    ) -> str:
        conversation = [dict(msg) for msg in messages]

        def call_model():
            payload_messages: list[dict] = []
            for msg in conversation:
                entry = {"role": msg["role"], "content": msg.get("content")}
                if "tool_calls" in msg:
                    entry["tool_calls"] = msg["tool_calls"]
                if msg.get("role") == "tool":
                    entry["tool_call_id"] = msg.get("tool_call_id")
                    entry["name"] = msg.get("name")
                payload_messages.append(entry)
            payload = {
                "model": self.model,
                "messages": payload_messages,
            }
            if tools:
                payload["tools"] = list(tools)
            if _LOG_MODEL_REQUESTS:
                try:
                    logger.info("Model request payload:\n%s", json.dumps(payload, ensure_ascii=False))
                except Exception:
                    logger.exception("Failed to log model request payload")
            return self._client.chat.completions.create(**payload)

        response = call_model()
        while True:
            choice = response.choices[0].message
            content = choice.content or ""
            tool_calls = getattr(choice, "tool_calls", None) or []
            assistant_entry = {"role": "assistant", "content": content}
            if tool_calls:
                assistant_entry["tool_calls"] = [
                    {
                        "id": call.id,
                        "type": "function",
                        "function": {
                            "name": call.function.name,
                            "arguments": call.function.arguments,
                        },
                    }
                    for call in tool_calls
                ]
            conversation.append(assistant_entry)
            if tool_calls and tool_executor:
                for call in tool_calls:
                    arguments = {}
                    if call.function.arguments:
                        arguments = json.loads(call.function.arguments)
                    tool_response = tool_executor(call.function.name, arguments)
                    conversation.append(
                        {
                            "role": "tool",
                            "tool_call_id": call.id,
                            "name": call.function.name,
                            "content": tool_response,
                        }
                    )
                response = call_model()
                continue
            return content


class EchoChatModel:
    """Offline fallback when no OpenAI API key is provided."""

    def generate_reply(
        self,
        messages: Sequence[dict],
        *,
        tools: Sequence[dict] | None = None,
        tool_executor: ToolExecutor | None = None,
    ) -> str:
        if tools and tool_executor:
            tool_name = tools[0]["function"]["name"]
            arguments = {"query": messages[-1]["content"], "top_k": 5}
            if tool_name == "ask_search_agent":
                arguments = {"search_task": messages[-1]["content"]}
            tool_executor(tool_name, arguments)
        if not messages:
            return "Hello! Add a message to begin the chat."
        content = messages[-1]["content"]
        return f"(offline) You said: {content}"


def build_chat_model(config: AppConfig) -> ChatModel:
    if config.openai.api_key:
        return OpenAIChatModel(
            api_key=config.openai.api_key,
            model=config.openai.model,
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


class OpenAIEmbeddingClient:
    def __init__(self, api_key: str, model: str = "text-embedding-3-large") -> None:
        if OpenAI is None:
            raise RuntimeError("openai package is required but not installed")
        if not api_key:
            raise RuntimeError("OpenAI API key is required for embeddings")
        self._client = OpenAI(api_key=api_key)
        self._model = model

    def embed(self, text: str) -> list[float]:
        normalized = (text or "").strip()
        if not normalized:
            raise RuntimeError("Text to embed cannot be empty")
        response = self._client.embeddings.create(
            model=self._model,
            input=normalized,
        )
        return list(response.data[0].embedding)


def build_embedding_client(config: AppConfig) -> EmbeddingClient | None:
    if config.openai.api_key:
        return OpenAIEmbeddingClient(config.openai.api_key, "text-embedding-3-large")
    return None


class OpenAIDocumentSummarizer:
    def __init__(self, api_key: str, model: str, tier: str) -> None:
        if OpenAI is None:
            raise RuntimeError("openai package is required but not installed")
        if not api_key:
            raise RuntimeError("OpenAI API key is required for summaries")
        self._client = OpenAI(api_key=api_key)
        self._model = model
        self._tier = tier

    def summarize(self, text: str) -> str:
        normalized = (text or "").strip()
        if not normalized:
            return ""
        system_prompt = (
            "You write concise two-sentence summaries that capture the essential ideas. "
            "Do not add commentary or headings."
        )
        response = self._client.chat.completions.create(
            model=self._model,
            messages=[
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": normalized[:8000]},
            ],
            service_tier=self._tier if self._tier else None,
        )
        return (response.choices[0].message.content or "").strip()


class SimpleDocumentSummarizer:
    def summarize(self, text: str) -> str:
        normalized = (text or "").strip()
        if not normalized:
            return ""
        sentences = normalized.replace("\n", " ").split(".")
        summary = ".".join(sentences[:2]).strip()
        if summary:
            if not summary.endswith("."):
                summary += "."
        return summary


def run_search_agent(config: AppConfig, prompt: str) -> str:
    if OpenAI is None:
        raise RuntimeError("openai package is required but not installed")
    if not config.openai.api_key:
        raise RuntimeError("Set OPENAI api_key in configuration for search agent support")
    normalized = (prompt or "").strip()
    if not normalized:
        raise RuntimeError("Search prompt cannot be empty")
    client = OpenAI(api_key=config.openai.api_key)
    response = client.chat.completions.create(
        model="gpt-4o-search-preview",
        messages=[
            {"role": "system", "content": """
            You are a focused web-search subagent.
            When given a search task, run a short, targeted web investigation and return concise, factual answers with explicit source attributions when possible.
            Output should be markdown.
            Prefer official documentation and reputable sources; if the required data is not findable, say so clearly and do not invent facts.
            When the task asks for data points, return them in a compact list."""},
            {"role": "user", "content": normalized},
        ],
    )
    return (response.choices[0].message.content or "").strip()


def build_document_summarizer(config: AppConfig) -> DocumentSummarizer | None:
    if config.openai.api_key:
        return OpenAIDocumentSummarizer(
            api_key=config.openai.api_key,
            model=config.openai.summarizer_model,
            tier=config.openai.summarizer_tier,
        )
    return None


__all__ = [
    "ChatModel",
    "ToolExecutor",
    "build_chat_model",
    "build_embedding_client",
    "build_document_summarizer",
    "OpenAIChatModel",
    "EchoChatModel",
    "EmbeddingClient",
    "OpenAIEmbeddingClient",
    "DocumentSummarizer",
    "transcribe_audio",
    "synthesize_speech",
    "run_search_agent",
]
