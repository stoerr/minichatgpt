from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
import configparser
import os


@dataclass(frozen=True)
class ServerSection:
    host: str
    port: int
    static_dir: Path
    database_path: Path


@dataclass(frozen=True)
class AuthSection:
    password: str


@dataclass(frozen=True)
class SyncSection:
    token: str
    max_file_bytes: int


@dataclass(frozen=True)
class OpenAISection:
    api_key: str | None
    model: str
    tts_voice: str
    tts_format: str
    summarizer_model: str
    summarizer_tier: str


@dataclass(frozen=True)
class AppConfig:
    server: ServerSection
    auth: AuthSection
    sync: SyncSection
    openai: OpenAISection
    raw_path: Path


class ConfigError(RuntimeError):
    """Raised when the configuration file is missing or malformed."""


DEFAULT_CONFIG_FILENAME = "minichatgpt.conf"


def _resolve_config_path(path: str | os.PathLike[str] | None = None) -> Path:
    env_override = os.getenv("MINICHATGPT_CONFIG")
    if path is not None:
        return Path(path).expanduser().resolve()
    if env_override:
        return Path(env_override).expanduser().resolve()
    return (Path.cwd() / DEFAULT_CONFIG_FILENAME).resolve()


def load_config(path: str | os.PathLike[str] | None = None) -> AppConfig:
    config_path = _resolve_config_path(path)
    parser = configparser.ConfigParser()
    if not config_path.exists():
        raise ConfigError(f"Configuration file not found: {config_path}")

    parser.read(config_path)

    def require(section: str, option: str) -> str:
        if parser.has_option(section, option):
            return parser.get(section, option).strip()
        raise ConfigError(f"Missing mandatory option '{option}' in section '{section}'")

    def optional(section: str, option: str, fallback: str) -> str:
        if parser.has_option(section, option):
            return parser.get(section, option).strip()
        return fallback

    server_section = ServerSection(
        host=optional("server", "host", "127.0.0.1"),
        port=int(optional("server", "port", "8000")),
        static_dir=(config_path.parent / optional("server", "static_dir", "static")).resolve(),
        database_path=(config_path.parent / optional("server", "database_path", "data/chat.db")).resolve(),
    )

    password = require("auth", "password")
    auth_section = AuthSection(password=password)

    sync_section = SyncSection(
        token=optional("sync", "token", "change-me-sync"),
        max_file_bytes=int(optional("sync", "max_file_bytes", "10485760")),
    )

    openai_section = OpenAISection(
        api_key=optional("openai", "api_key", "") or None,
        model=optional("openai", "model", "gpt-4o-mini"),
        tts_voice=optional("openai", "tts_voice", "alloy"),
        tts_format=optional("openai", "tts_format", "mp3"),
        summarizer_model=optional("openai", "summarizer_model", "gpt-5-nano"),
        summarizer_tier=optional("openai", "summarizer_tier", "flex"),
    )

    return AppConfig(
        server=server_section,
        auth=auth_section,
        sync=sync_section,
        openai=openai_section,
        raw_path=config_path,
    )


__all__ = [
    "AppConfig",
    "AuthSection",
    "OpenAISection",
    "ServerSection",
    "SyncSection",
    "load_config",
    "ConfigError",
]
