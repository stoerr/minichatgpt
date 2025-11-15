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
    def generate_reply(self, messages):
        if not messages:
            return ""
        return f"echo: {messages[-1]['content']}"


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

            [openai]
            api_key =
            model = gpt-4o-mini
            temperature = 0.1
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

    with TestClient(app) as test_client:
        test_client.captured_transcriptions = captured  # type: ignore[attr-defined]
        yield test_client
