from __future__ import annotations

import json
import logging
import os
from dataclasses import dataclass
from io import BytesIO
from typing import Callable, Protocol, Sequence
from datetime import datetime, timezone
from pathlib import Path
import uuid
import base64
import os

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
            # perform the model call
            response = self._client.chat.completions.create(**payload)

            # prepare serializable request payload for logging
            payload_for_log = {"model": payload.get("model"), "messages": payload.get("messages")}
            if "tools" in payload:
                payload_for_log["tools"] = payload.get("tools")

            # extract response content for logging
            try:
                choice = response.choices[0].message
                resp_content = choice.content or ""
                tool_calls = getattr(choice, "tool_calls", None) or []
                resp_for_log: dict = {"content": resp_content}
                if tool_calls:
                    calls = []
                    for call in tool_calls:
                        calls.append(
                            {
                                "id": getattr(call, "id", None),
                                "function": {
                                    "name": getattr(call.function, "name", None),
                                    "arguments": getattr(call.function, "arguments", None),
                                },
                            }
                        )
                    resp_for_log["tool_calls"] = calls
            except Exception:
                resp_for_log = {"content": ""}

            # write logs if enabled (REQUEST_LOG_DIR)
            try:
                _write_model_log_pair(payload_for_log, resp_for_log)
            except Exception:
                logger.exception("Failed to write model logs")

            return response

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


# Helpers for logging model requests/responses. Logs are enabled when
# REQUEST_LOG_DIR environment variable is set. Each call writes two files
# <ts>-<id>-req.json and <ts>-<id>-resp.json containing ONLY the body as
# formatted JSON (either the JSON payload, {"text": "..."} for text, or
# {"body_base64": "..."} for binary).
def _format_body_bytes_from_obj(obj) -> bytes:
    try:
        return (json.dumps(obj, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    except Exception:
        # Fallback: stringify
        try:
            return (json.dumps({"text": str(obj)}, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
        except Exception:
            return b"null\n"


def _format_string_body_as_json_bytes(s: str) -> bytes:
    # Try to parse as JSON first
    if not s:
        return (json.dumps(None) + "\n").encode("utf-8")
    try:
        parsed = json.loads(s)
        return (json.dumps(parsed, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    except Exception:
        # Not JSON, treat as text
        return (json.dumps({"text": s}, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def _write_model_log_pair(req_obj, resp_obj) -> None:
    dir_env = os.getenv("REQUEST_LOG_DIR")
    if not dir_env:
        return
    log_dir = Path(dir_env)
    try:
        log_dir.mkdir(parents=True, exist_ok=True)
    except Exception:
        logger.exception("Cannot create REQUEST_LOG_DIR %s", log_dir)
        return

    ts = datetime.now(timezone.utc).astimezone().strftime("%Y%m%dT%H%M%S")
    rid = uuid.uuid4().hex[:8]
    base = f"{ts}-{rid}"
    req_path = log_dir / f"{base}-req.json"
    resp_path = log_dir / f"{base}-resp.json"

    # Prepare request bytes
    try:
        if isinstance(req_obj, (dict, list)):
            req_bytes = _format_body_bytes_from_obj(req_obj)
        else:
            # stringify and attempt JSON parse for textual content
            req_text = str(req_obj)
            req_bytes = _format_string_body_as_json_bytes(req_text)
    except Exception:
        req_bytes = b"null\n"

    # Prepare response bytes
    try:
        if isinstance(resp_obj, (dict, list)):
            resp_bytes = _format_body_bytes_from_obj(resp_obj)
        else:
            resp_text = str(resp_obj)
            resp_bytes = _format_string_body_as_json_bytes(resp_text)
    except Exception:
        resp_bytes = b"null\n"

    try:
        req_path.write_bytes(req_bytes)
        resp_path.write_bytes(resp_bytes)
    except Exception:
        logger.exception("Failed to write model request/response logs for %s", base)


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
