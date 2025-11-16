from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
import sqlite3
import threading
import uuid
from typing import Iterable, List


ISO_FORMAT = "%Y-%m-%dT%H:%M:%S.%fZ"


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

    def init_schema(self) -> None:
        with self._conn:
            self._conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS conversations (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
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

    def close(self) -> None:
        self._conn.close()

    def _now(self) -> str:
        return datetime.now(timezone.utc).strftime(ISO_FORMAT)

    def _execute(self, query: str, params: Iterable) -> sqlite3.Cursor:
        with self._lock:
            cur = self._conn.execute(query, tuple(params))
            self._conn.commit()
            return cur

    def list_conversations(self) -> List[dict]:
        cursor = self._conn.execute(
            "SELECT id, title, created_at, updated_at FROM conversations ORDER BY updated_at DESC"
        )
        return [dict(row) for row in cursor.fetchall()]

    def get_conversation(self, conversation_id: str) -> dict | None:
        convo_cur = self._conn.execute(
            "SELECT id, title, created_at, updated_at FROM conversations WHERE id = ?",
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

    def create_conversation(self, title: str) -> str:
        conversation_id = uuid.uuid4().hex
        now = self._now()
        self._execute(
            "INSERT INTO conversations (id, title, created_at, updated_at) VALUES (?, ?, ?, ?)",
            (conversation_id, title, now, now),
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
