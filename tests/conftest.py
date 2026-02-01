from __future__ import annotations

from pathlib import Path
import sys
import textwrap

import pytest
from fastapi.testclient import TestClient

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from server.app import create_app


class DummyModel:
    def __init__(self):
        self.tool_payloads: list[str] = []
        self.last_messages: list[dict] = []
        self.last_tools: list[dict] | None = None

    def generate_reply(self, messages, *, tools=None, tool_executor=None):
        self.last_messages = [dict(msg) for msg in messages]
        self.last_tools = [dict(tool) for tool in tools] if tools else None
        if not messages:
            return ""
        last_content = messages[-1].get("content")
        if not tools or not tool_executor:
            return f"echo: {last_content}"
        normalized_prompt = (last_content or "").lower()
        search_tools = [
            tool
            for tool in tools or []
            if "search" in (tool.get("function", {}).get("name", ""))
        ]
        force_tool_usage = "use_tools" in normalized_prompt
        if not (search_tools or force_tool_usage):
            return f"echo: {last_content}"
        selected_tools = tools if force_tool_usage else search_tools
        outputs: list[str] = []
        query_payload = last_content if isinstance(last_content, str) else ""
        for tool in selected_tools:
            tool_name = tool["function"]["name"]
            if tool_name == "ask_search_agent":
                arguments = {"search_task": query_payload}
            else:
                arguments = {"query": query_payload}
            payload = tool_executor(tool_name, arguments)
            self.tool_payloads.append(payload)
            outputs.append(payload)
        return " | ".join(outputs)


class DummyEmbedder:
    def __init__(self):
        self.calls: list[str] = []

    def embed(self, text: str) -> list[float]:
        self.calls.append(text)
        base = max(1, len(text))
        return [float((base % 5) + 1), float((base % 7) + 1), float((base % 11) + 1)]


class DummySummarizer:
    def __init__(self):
        self.calls: list[str] = []

    def summarize(self, text: str) -> str:
        normalized = (text or "").strip()
        self.calls.append(normalized)
        snippet = normalized.replace("\n", " ")[:20]
        return f"LLM:{snippet}" if snippet else "LLM:"


@pytest.fixture
def config_file(tmp_path: Path) -> Path:
    config_path = tmp_path / "minichatgpt.conf"
    static_dir = tmp_path / "static"
    database_path = tmp_path / "chat.db"
    config_path.write_text(
        textwrap.dedent(
            f"""
            [server]
            host = 127.0.0.1
            port = 9000
            static_dir = {static_dir}
            database_path = {database_path}

            [auth]
            password = test-token

            [sync]
            token = sync-token
            max_file_bytes = 1048576

            [openai]
            api_key =
            model = gpt-4o-mini
            tts_voice = alloy
            tts_format = mp3
            """
        ).strip()
    )
    return config_path


@pytest.fixture
def client(config_file: Path) -> TestClient:
    app = create_app(config_file)
    dummy = DummyModel()
    dependency = app.state.get_chat_model_dependency
    app.dependency_overrides[dependency] = lambda: dummy
    captured: dict = {}

    def stub_transcriber(file_bytes, filename, mime_type, prompt):
        captured["prompt"] = prompt
        captured["filename"] = filename
        captured["mime_type"] = mime_type
        captured["payload"] = file_bytes
        return "stub transcript"

    transcriber_dep = app.state.get_transcriber_dependency
    app.dependency_overrides[transcriber_dep] = lambda: stub_transcriber

    def stub_tts(text: str) -> tuple[bytes, str]:
        captured["tts_text"] = text
        return b"stub audio", "audio/wav"

    tts_dep = app.state.get_tts_dependency
    app.dependency_overrides[tts_dep] = lambda: stub_tts

    embedder = DummyEmbedder()
    embedder_dep = app.state.get_embedding_dependency
    app.dependency_overrides[embedder_dep] = lambda: embedder

    summarizer = DummySummarizer()
    summarizer_dep = getattr(app.state, "get_document_summarizer_dependency", None)
    if summarizer_dep:
        app.dependency_overrides[summarizer_dep] = lambda: summarizer

    search_agent_dep = getattr(app.state, "get_search_agent_dependency", None)
    if search_agent_dep:
        app.dependency_overrides[search_agent_dep] = lambda: (lambda query: f"search-results:{query}")

    with TestClient(app) as test_client:
        test_client.captured_transcriptions = captured  # type: ignore[attr-defined]
        test_client.dummy_model = dummy  # type: ignore[attr-defined]
        test_client.captured_embeddings = embedder.calls  # type: ignore[attr-defined]
        test_client.dummy_summarizer = summarizer  # type: ignore[attr-defined]
        yield test_client
