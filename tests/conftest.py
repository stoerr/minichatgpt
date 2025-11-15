from __future__ import annotations

from pathlib import Path
import textwrap

import pytest
from fastapi.testclient import TestClient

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
    test_client = TestClient(app)
    yield test_client
    test_client.close()
