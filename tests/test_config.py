from __future__ import annotations

from pathlib import Path
import textwrap

import pytest

from server.config import ConfigError, load_config


def test_loads_config_sections(tmp_path: Path) -> None:
    config_path = tmp_path / "minichatgpt.conf"
    config_path.write_text(
        textwrap.dedent(
            """
            [server]
            host = 0.0.0.0
            port = 8123
            static_dir = static
            database_path = data/chat.db

            [auth]
            password = abc123

            [openai]
            api_key = sample
            model = gpt-4o-mini
            temperature = 0.2
            tts_voice = verse
            tts_format = wav
            """
        ).strip()
    )
    cfg = load_config(config_path)
    assert cfg.auth.password == "abc123"
    assert cfg.server.port == 8123
    assert cfg.openai.api_key == "sample"
    assert cfg.openai.tts_voice == "verse"
    assert cfg.openai.tts_format == "wav"


def test_missing_config_file(tmp_path: Path) -> None:
    missing = tmp_path / "does-not-exist.conf"
    with pytest.raises(ConfigError):
        load_config(missing)
