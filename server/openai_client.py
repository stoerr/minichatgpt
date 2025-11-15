from __future__ import annotations

from dataclasses import dataclass
from typing import Protocol, Sequence

try:
    from openai import OpenAI
except ImportError:  # pragma: no cover - handled via dependency declaration
    OpenAI = None  # type: ignore

from .config import AppConfig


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


__all__ = ["ChatModel", "build_chat_model", "OpenAIChatModel", "EchoChatModel"]
