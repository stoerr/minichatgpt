from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
import sqlite3
import threading
import uuid
from typing import Iterable, List, Optional


ISO_FORMAT = "%Y-%m-%dT%H:%M:%S.%fZ"
DEFAULT_PROJECT_ID = "default"


@dataclass(frozen=True)
class Message:
    role: str
    content: str
    created_at: str

    def to_dict(self) -> dict:
        return {"role": self.role, "content": self.content, "created_at": self.created_at}


class Database:
    """SQLite helper responsible for persisting conversations and messages."""

    def __init__(self, path: Path):
        self.path = Path(path)
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.Lock()
        self._conn = sqlite3.connect(self.path, check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        with self._conn:
            self._conn.execute("PRAGMA foreign_keys = ON;")

    def init_schema(self) -> None:
        with self._conn:
            self._conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS projects (
                    id TEXT PRIMARY KEY,
                    name TEXT NOT NULL,
                    description TEXT NOT NULL DEFAULT '',
                    system_prompt TEXT NOT NULL DEFAULT '',
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS conversations (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    project_id TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE RESTRICT
                );

                CREATE TABLE IF NOT EXISTS messages (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    conversation_id TEXT NOT NULL,
                    role TEXT NOT NULL,
                    content TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    FOREIGN KEY(conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
                );

                CREATE INDEX IF NOT EXISTS idx_messages_conversation
                    ON messages(conversation_id, id);
                """
            )
        self._ensure_default_project()
        self._ensure_project_column()

    def close(self) -> None:
        self._conn.close()

    def _now(self) -> str:
        return datetime.now(timezone.utc).strftime(ISO_FORMAT)

    def _execute(self, query: str, params: Iterable) -> sqlite3.Cursor:
        with self._lock:
            cur = self._conn.execute(query, tuple(params))
            self._conn.commit()
            return cur

    def _ensure_default_project(self) -> None:
        now = self._now()
        self._execute(
            """
            INSERT OR IGNORE INTO projects (id, name, description, system_prompt, created_at, updated_at)
            VALUES (?, 'Default', '', '', ?, ?)
            """,
            (DEFAULT_PROJECT_ID, now, now),
        )

    def _ensure_project_column(self) -> None:
        """Ensure existing installations add the project_id column."""
        cursor = self._conn.execute("PRAGMA table_info(conversations)")
        columns = {row["name"] for row in cursor.fetchall()}
        if "project_id" not in columns:
            self._conn.execute("ALTER TABLE conversations ADD COLUMN project_id TEXT")
            self._conn.execute(
                "UPDATE conversations SET project_id = ? WHERE project_id IS NULL OR project_id = ''",
                (DEFAULT_PROJECT_ID,),
            )
            self._conn.commit()
        else:
            self._conn.execute(
                "UPDATE conversations SET project_id = ? WHERE project_id IS NULL OR project_id = ''",
                (DEFAULT_PROJECT_ID,),
            )
            self._conn.commit()

    # Project helpers
    def list_projects(self) -> List[dict]:
        cursor = self._conn.execute(
            "SELECT id, name, description, system_prompt, created_at, updated_at FROM projects ORDER BY name COLLATE NOCASE"
        )
        rows = []
        for row in cursor.fetchall():
            payload = dict(row)
            payload["is_default"] = payload["id"] == DEFAULT_PROJECT_ID
            rows.append(payload)
        return rows

    def get_project(self, project_id: str) -> Optional[dict]:
        cursor = self._conn.execute(
            "SELECT id, name, description, system_prompt, created_at, updated_at FROM projects WHERE id = ?",
            (project_id,),
        )
        row = cursor.fetchone()
        if not row:
            return None
        payload = dict(row)
        payload["is_default"] = payload["id"] == DEFAULT_PROJECT_ID
        return payload

    def create_project(self, name: str, description: str, system_prompt: str) -> str:
        project_id = uuid.uuid4().hex
        now = self._now()
        self._execute(
            """
            INSERT INTO projects (id, name, description, system_prompt, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            (project_id, name, description, system_prompt, now, now),
        )
        return project_id

    def update_project(self, project_id: str, *, name: str, description: str, system_prompt: str) -> None:
        now = self._now()
        self._execute(
            """
            UPDATE projects
            SET name = ?, description = ?, system_prompt = ?, updated_at = ?
            WHERE id = ?
            """,
            (name, description, system_prompt, now, project_id),
        )

    def list_conversations(self, project_id: str | None = None) -> List[dict]:
        if project_id:
            cursor = self._conn.execute(
                """
                SELECT id, title, created_at, updated_at, project_id
                FROM conversations
                WHERE project_id = ?
                ORDER BY updated_at DESC
                """,
                (project_id,),
            )
        else:
            cursor = self._conn.execute(
                "SELECT id, title, created_at, updated_at, project_id FROM conversations ORDER BY updated_at DESC"
            )
        return [dict(row) for row in cursor.fetchall()]

    def get_conversation(self, conversation_id: str) -> dict | None:
        convo_cur = self._conn.execute(
            "SELECT id, title, created_at, updated_at, project_id FROM conversations WHERE id = ?",
            (conversation_id,),
        )
        row = convo_cur.fetchone()
        if not row:
            return None
        messages_cur = self._conn.execute(
            "SELECT role, content, created_at FROM messages WHERE conversation_id = ? ORDER BY id",
            (conversation_id,),
        )
        messages = [Message(**dict(msg_row)) for msg_row in messages_cur.fetchall()]
        payload = dict(row)
        payload["messages"] = messages
        return payload

    def create_conversation(self, title: str, project_id: str) -> str:
        conversation_id = uuid.uuid4().hex
        now = self._now()
        self._execute(
            "INSERT INTO conversations (id, title, project_id, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
            (conversation_id, title, project_id, now, now),
        )
        return conversation_id

    def update_title(self, conversation_id: str, title: str) -> None:
        now = self._now()
        self._execute(
            "UPDATE conversations SET title = ?, updated_at = ? WHERE id = ?",
            (title, now, conversation_id),
        )

    def delete_conversation(self, conversation_id: str) -> None:
        self._execute("DELETE FROM conversations WHERE id = ?", (conversation_id,))

    def move_conversation(self, conversation_id: str, project_id: str) -> None:
        now = self._now()
        self._execute(
            "UPDATE conversations SET project_id = ?, updated_at = ? WHERE id = ?",
            (project_id, now, conversation_id),
        )

    def replace_with_compact_message(self, conversation_id: str, content: str) -> None:
        now = self._now()
        compact_prompt = "What did we talk about?"
        messages = [
            ("user", compact_prompt, now),
            ("assistant", content, self._now()),
        ]
        with self._lock:
            self._conn.execute("DELETE FROM messages WHERE conversation_id = ?", (conversation_id,))
            for role, message_content, created_at in messages:
                self._conn.execute(
                    "INSERT INTO messages (conversation_id, role, content, created_at) VALUES (?, ?, ?, ?)",
                    (conversation_id, role, message_content, created_at),
                )
            self._conn.execute(
                "UPDATE conversations SET updated_at = ? WHERE id = ?",
                (now, conversation_id),
            )
            self._conn.commit()

    def append_message(self, conversation_id: str, role: str, content: str) -> None:
        now = self._now()
        with self._lock:
            self._conn.execute(
                "INSERT INTO messages (conversation_id, role, content, created_at) VALUES (?, ?, ?, ?)",
                (conversation_id, role, content, now),
            )
            self._conn.execute(
                "UPDATE conversations SET updated_at = ? WHERE id = ?",
                (now, conversation_id),
            )
            self._conn.commit()
