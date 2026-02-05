from __future__ import annotations

from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path
import sqlite3
import threading
import uuid
import json
import math
from typing import Any, Dict, Iterable, List, Optional


ISO_FORMAT = "%Y-%m-%dT%H:%M:%S.%fZ"
DEFAULT_PROJECT_ID = "default"


@dataclass(frozen=True)
class Message:
    id: int
    parent_id: int | None
    role: str
    content: str
    created_at: str
    metadata: Dict[str, Any] = field(default_factory=dict)
    tool_calls: list[dict] | None = None
    tool_call_id: str | None = None
    name: str | None = None
    branch_index: int | None = None
    branch_count: int | None = None
    branch_prev_id: int | None = None
    branch_next_id: int | None = None

    def to_dict(self, *, include_branch: bool = True) -> dict:
        payload = {
            "role": self.role,
            "content": self.content,
            "created_at": self.created_at,
            "metadata": dict(self.metadata or {}),
        }
        if self.tool_calls is not None:
            payload["tool_calls"] = self.tool_calls
        if self.tool_call_id:
            payload["tool_call_id"] = self.tool_call_id
        if self.name:
            payload["name"] = self.name
        if include_branch:
            payload["id"] = self.id
            payload["branch_index"] = self.branch_index
            payload["branch_count"] = self.branch_count
            payload["branch_prev_id"] = self.branch_prev_id
            payload["branch_next_id"] = self.branch_next_id
        return payload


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
                    notes TEXT NOT NULL DEFAULT '',
                    system_prompt TEXT NOT NULL DEFAULT '',
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS conversations (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    project_id TEXT NOT NULL,
                    search_agent_enabled INTEGER NOT NULL DEFAULT 0,
                    canvas_markdown TEXT NOT NULL DEFAULT '',
                    canvas_updated_at TEXT,
                    canvas_updated_by TEXT,
                    root_message_id INTEGER,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE RESTRICT
                );

                CREATE TABLE IF NOT EXISTS messages (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    conversation_id TEXT NOT NULL,
                    parent_id INTEGER,
                    active_child_id INTEGER,
                    role TEXT NOT NULL,
                    content TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    metadata TEXT NOT NULL DEFAULT '{}',
                    FOREIGN KEY(conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
                );

                CREATE INDEX IF NOT EXISTS idx_messages_conversation
                    ON messages(conversation_id, id);

                CREATE TABLE IF NOT EXISTS documents (
                    id TEXT PRIMARY KEY,
                    project_id TEXT NOT NULL,
                    kb_file_id TEXT,
                    name TEXT NOT NULL,
                    original_filename TEXT NOT NULL,
                    mime_type TEXT NOT NULL,
                    size INTEGER NOT NULL,
                    content TEXT NOT NULL,
                    summary TEXT NOT NULL DEFAULT '',
                    embedding TEXT NOT NULL,
                    embedding_norm REAL NOT NULL,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE CASCADE
                );

                CREATE INDEX IF NOT EXISTS idx_documents_project
                    ON documents(project_id);

                CREATE TABLE IF NOT EXISTS document_chunks (
                    id TEXT PRIMARY KEY,
                    document_id TEXT NOT NULL,
                    project_id TEXT NOT NULL,
                    chunk_index INTEGER NOT NULL,
                    heading TEXT NOT NULL,
                    content TEXT NOT NULL,
                    summary TEXT NOT NULL,
                    embedding TEXT NOT NULL,
                    embedding_norm REAL NOT NULL,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    FOREIGN KEY(document_id) REFERENCES documents(id) ON DELETE CASCADE,
                    FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE CASCADE
                );

                CREATE INDEX IF NOT EXISTS idx_document_chunks_project
                    ON document_chunks(project_id, chunk_index);

                CREATE TABLE IF NOT EXISTS kb_files (
                    id TEXT PRIMARY KEY,
                    project_id TEXT NOT NULL,
                    path TEXT NOT NULL,
                    md5 TEXT NOT NULL,
                    size INTEGER NOT NULL,
                    content BLOB NOT NULL,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE CASCADE
                );

                CREATE UNIQUE INDEX IF NOT EXISTS idx_kb_files_project_path
                    ON kb_files(project_id, path);
                CREATE INDEX IF NOT EXISTS idx_kb_files_project
                    ON kb_files(project_id);
                """
            )
        self._ensure_project_notes_column()
        self._ensure_default_project()
        self._ensure_project_column()
        self._ensure_search_agent_column()
        self._ensure_canvas_columns()
        self._ensure_message_metadata_column()
        self._ensure_message_tree_columns()
        self._ensure_document_summary_column()
        self._ensure_chunk_table()
        self._ensure_kb_tables()
        self._ensure_kb_link_column()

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
            INSERT OR IGNORE INTO projects (id, name, description, notes, system_prompt, created_at, updated_at)
            VALUES (?, 'Default', '', '', '', ?, ?)
            """,
            (DEFAULT_PROJECT_ID, now, now),
        )

    def _ensure_project_notes_column(self) -> None:
        cursor = self._conn.execute("PRAGMA table_info(projects)")
        columns = {row["name"] for row in cursor.fetchall()}
        if "notes" not in columns:
            self._conn.execute("ALTER TABLE projects ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
            self._conn.commit()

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

    def _ensure_search_agent_column(self) -> None:
        cursor = self._conn.execute("PRAGMA table_info(conversations)")
        columns = {row["name"] for row in cursor.fetchall()}
        if "search_agent_enabled" not in columns:
            self._conn.execute(
                "ALTER TABLE conversations ADD COLUMN search_agent_enabled INTEGER NOT NULL DEFAULT 0"
            )
            self._conn.commit()

    def _ensure_canvas_columns(self) -> None:
        cursor = self._conn.execute("PRAGMA table_info(conversations)")
        columns = {row["name"] for row in cursor.fetchall()}
        if "canvas_markdown" not in columns:
            self._conn.execute(
                "ALTER TABLE conversations ADD COLUMN canvas_markdown TEXT NOT NULL DEFAULT ''"
            )
            self._conn.commit()
        if "canvas_updated_at" not in columns:
            self._conn.execute("ALTER TABLE conversations ADD COLUMN canvas_updated_at TEXT")
            self._conn.commit()
        if "canvas_updated_by" not in columns:
            self._conn.execute("ALTER TABLE conversations ADD COLUMN canvas_updated_by TEXT")
            self._conn.commit()

    def _ensure_message_metadata_column(self) -> None:
        cursor = self._conn.execute("PRAGMA table_info(messages)")
        columns = {row["name"] for row in cursor.fetchall()}
        if "metadata" not in columns:
            self._conn.execute(
                "ALTER TABLE messages ADD COLUMN metadata TEXT NOT NULL DEFAULT '{}'"
            )
            self._conn.commit()

    def _ensure_message_tree_columns(self) -> None:
        msg_cursor = self._conn.execute("PRAGMA table_info(messages)")
        msg_columns = {row["name"] for row in msg_cursor.fetchall()}
        added_tree_column = False
        if "parent_id" not in msg_columns:
            self._conn.execute("ALTER TABLE messages ADD COLUMN parent_id INTEGER")
            added_tree_column = True
        if "active_child_id" not in msg_columns:
            self._conn.execute("ALTER TABLE messages ADD COLUMN active_child_id INTEGER")
            added_tree_column = True
        convo_cursor = self._conn.execute("PRAGMA table_info(conversations)")
        convo_columns = {row["name"] for row in convo_cursor.fetchall()}
        added_root_column = False
        if "root_message_id" not in convo_columns:
            self._conn.execute("ALTER TABLE conversations ADD COLUMN root_message_id INTEGER")
            added_root_column = True
        if added_tree_column or added_root_column:
            self._conn.commit()
            self._backfill_message_tree()
        else:
            self._ensure_root_message_ids()

    def _ensure_root_message_ids(self) -> None:
        conversations = self._conn.execute(
            "SELECT id FROM conversations WHERE root_message_id IS NULL"
        ).fetchall()
        if not conversations:
            return
        with self._lock:
            for row in conversations:
                convo_id = row["id"]
                cursor = self._conn.execute(
                    "SELECT id FROM messages WHERE conversation_id = ? ORDER BY id LIMIT 1",
                    (convo_id,),
                )
                message_row = cursor.fetchone()
                if message_row:
                    self._conn.execute(
                        "UPDATE conversations SET root_message_id = ? WHERE id = ?",
                        (message_row["id"], convo_id),
                    )
            self._conn.commit()

    def _backfill_message_tree(self) -> None:
        conversations = self._conn.execute("SELECT id FROM conversations").fetchall()
        with self._lock:
            for convo in conversations:
                convo_id = convo["id"]
                rows = self._conn.execute(
                    "SELECT id FROM messages WHERE conversation_id = ? ORDER BY id",
                    (convo_id,),
                ).fetchall()
                if not rows:
                    continue
                root_id = rows[0]["id"]
                self._conn.execute(
                    "UPDATE conversations SET root_message_id = ? WHERE id = ? AND root_message_id IS NULL",
                    (root_id, convo_id),
                )
                for idx, row in enumerate(rows):
                    parent_id = rows[idx - 1]["id"] if idx > 0 else None
                    active_child_id = rows[idx + 1]["id"] if idx + 1 < len(rows) else None
                    self._conn.execute(
                        """
                        UPDATE messages
                        SET parent_id = ?, active_child_id = ?
                        WHERE id = ? AND (parent_id IS NULL AND active_child_id IS NULL)
                        """,
                        (parent_id, active_child_id, row["id"]),
                    )
            self._conn.commit()

    def _set_root_message_id(self, conversation_id: str, message_id: int) -> None:
        now = self._now()
        self._execute(
            "UPDATE conversations SET root_message_id = ?, updated_at = ? WHERE id = ?",
            (message_id, now, conversation_id),
        )

    def _set_active_child_id(self, parent_id: int, child_id: int) -> None:
        self._execute(
            "UPDATE messages SET active_child_id = ? WHERE id = ?",
            (child_id, parent_id),
        )

    def _ensure_document_summary_column(self) -> None:
        cursor = self._conn.execute("PRAGMA table_info(documents)")
        columns = {row["name"] for row in cursor.fetchall()}
        if "summary" not in columns:
            self._conn.execute("ALTER TABLE documents ADD COLUMN summary TEXT NOT NULL DEFAULT ''")
            self._conn.commit()
        if "kb_file_id" not in columns:
            self._conn.execute("ALTER TABLE documents ADD COLUMN kb_file_id TEXT")
            self._conn.commit()

    def _ensure_chunk_table(self) -> None:
        with self._conn:
            self._conn.execute(
                """
                CREATE TABLE IF NOT EXISTS document_chunks (
                    id TEXT PRIMARY KEY,
                    document_id TEXT NOT NULL,
                    project_id TEXT NOT NULL,
                    chunk_index INTEGER NOT NULL,
                    heading TEXT NOT NULL,
                    content TEXT NOT NULL,
                    summary TEXT NOT NULL,
                    embedding TEXT NOT NULL,
                    embedding_norm REAL NOT NULL,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    FOREIGN KEY(document_id) REFERENCES documents(id) ON DELETE CASCADE,
                    FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE CASCADE
                );
                """
            )
            self._conn.execute(
                """
                CREATE INDEX IF NOT EXISTS idx_document_chunks_project
                    ON document_chunks(project_id, chunk_index);
                """
            )

    # Project helpers
    def list_projects(self) -> List[dict]:
        cursor = self._conn.execute(
            "SELECT id, name, description, notes, system_prompt, created_at, updated_at FROM projects ORDER BY name COLLATE NOCASE"
        )
        rows = []
        for row in cursor.fetchall():
            payload = dict(row)
            payload["is_default"] = payload["id"] == DEFAULT_PROJECT_ID
            rows.append(payload)
        return rows

    def get_project(self, project_id: str) -> Optional[dict]:
        cursor = self._conn.execute(
            "SELECT id, name, description, notes, system_prompt, created_at, updated_at FROM projects WHERE id = ?",
            (project_id,),
        )
        row = cursor.fetchone()
        if not row:
            return None
        payload = dict(row)
        payload["is_default"] = payload["id"] == DEFAULT_PROJECT_ID
        return payload

    def create_project(self, name: str, description: str, notes: str, system_prompt: str) -> str:
        project_id = uuid.uuid4().hex
        now = self._now()
        self._execute(
            """
            INSERT INTO projects (id, name, description, notes, system_prompt, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """,
            (project_id, name, description, notes, system_prompt, now, now),
        )
        return project_id

    def update_project(
        self, project_id: str, *, name: str, description: str, notes: str, system_prompt: str
    ) -> None:
        now = self._now()
        self._execute(
            """
            UPDATE projects
            SET name = ?, description = ?, notes = ?, system_prompt = ?, updated_at = ?
            WHERE id = ?
            """,
            (name, description, notes, system_prompt, now, project_id),
        )

    def list_conversations(self, project_id: str | None = None) -> List[dict]:
        if project_id:
            cursor = self._conn.execute(
                """
                SELECT id, title, created_at, updated_at, project_id, search_agent_enabled
                FROM conversations
                WHERE project_id = ?
                ORDER BY updated_at DESC
                """,
                (project_id,),
            )
        else:
            cursor = self._conn.execute(
                "SELECT id, title, created_at, updated_at, project_id, search_agent_enabled FROM conversations ORDER BY updated_at DESC"
            )
        return [dict(row) for row in cursor.fetchall()]

    def get_conversation(self, conversation_id: str) -> dict | None:
        convo_cur = self._conn.execute(
            """
            SELECT id, title, created_at, updated_at, project_id, search_agent_enabled,
                   canvas_markdown, canvas_updated_at, canvas_updated_by, root_message_id
            FROM conversations
            WHERE id = ?
            """,
            (conversation_id,),
        )
        row = convo_cur.fetchone()
        if not row:
            return None
        messages_cur = self._conn.execute(
            """
            SELECT id, parent_id, active_child_id, role, content, created_at, metadata
            FROM messages
            WHERE conversation_id = ?
            ORDER BY id
            """,
            (conversation_id,),
        )
        message_rows = messages_cur.fetchall()
        if not message_rows:
            payload = dict(row)
            payload["messages"] = []
            return payload
        root_message_id = row["root_message_id"] if "root_message_id" in row.keys() else None
        if not root_message_id:
            root_message_id = message_rows[0]["id"]
            self._set_root_message_id(conversation_id, root_message_id)
        messages_by_id: Dict[int, sqlite3.Row] = {msg_row["id"]: msg_row for msg_row in message_rows}
        children_by_parent: Dict[int, List[int]] = {}
        user_children_by_parent: Dict[int | None, List[int]] = {}
        for msg_row in message_rows:
            parent_id = msg_row["parent_id"]
            if parent_id is not None:
                children_by_parent.setdefault(parent_id, []).append(msg_row["id"])
            if msg_row["role"] == "user":
                user_children_by_parent.setdefault(parent_id, []).append(msg_row["id"])
        messages: List[Message] = []
        visited: set[int] = set()
        current_id: int | None = root_message_id
        while current_id is not None and current_id not in visited:
            msg_row = messages_by_id.get(current_id)
            if not msg_row:
                break
            visited.add(current_id)
            metadata = msg_row["metadata"]
            parsed: Dict[str, Any] = {}
            if metadata:
                try:
                    parsed = json.loads(metadata)
                except json.JSONDecodeError:
                    parsed = {}
            tool_calls = parsed.pop("tool_calls", None)
            tool_call_id = parsed.pop("tool_call_id", None)
            tool_name = parsed.pop("name", None)
            branch_index = None
            branch_count = None
            branch_prev_id = None
            branch_next_id = None
            if msg_row["role"] == "user":
                siblings = user_children_by_parent.get(msg_row["parent_id"], [])
                if siblings:
                    branch_count = len(siblings)
                    branch_index = siblings.index(current_id) + 1
                    if branch_index > 1:
                        branch_prev_id = siblings[branch_index - 2]
                    if branch_index < branch_count:
                        branch_next_id = siblings[branch_index]
            messages.append(
                Message(
                    id=msg_row["id"],
                    parent_id=msg_row["parent_id"],
                    role=msg_row["role"],
                    content=msg_row["content"],
                    created_at=msg_row["created_at"],
                    metadata=parsed,
                    tool_calls=tool_calls,
                    tool_call_id=tool_call_id,
                    name=tool_name,
                    branch_index=branch_index,
                    branch_count=branch_count,
                    branch_prev_id=branch_prev_id,
                    branch_next_id=branch_next_id,
                )
            )
            next_id = msg_row["active_child_id"]
            if next_id is None:
                children = children_by_parent.get(current_id, [])
                if children:
                    next_id = children[-1]
            current_id = next_id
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

    def update_canvas(self, conversation_id: str, markdown: str, updated_by: str) -> None:
        now = self._now()
        self._execute(
            """
            UPDATE conversations
            SET canvas_markdown = ?, canvas_updated_at = ?, canvas_updated_by = ?, updated_at = ?
            WHERE id = ?
            """,
            (markdown, now, updated_by, now, conversation_id),
        )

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
        with self._lock:
            self._conn.execute("DELETE FROM messages WHERE conversation_id = ?", (conversation_id,))
            self._conn.execute(
                """
                INSERT INTO messages (conversation_id, parent_id, active_child_id, role, content, created_at, metadata)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (conversation_id, None, None, "user", compact_prompt, now, json.dumps({})),
            )
            root_id = self._conn.execute("SELECT last_insert_rowid()").fetchone()[0]
            assistant_created_at = self._now()
            self._conn.execute(
                """
                INSERT INTO messages (conversation_id, parent_id, active_child_id, role, content, created_at, metadata)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (conversation_id, root_id, None, "assistant", content, assistant_created_at, json.dumps({})),
            )
            assistant_id = self._conn.execute("SELECT last_insert_rowid()").fetchone()[0]
            self._conn.execute(
                "UPDATE messages SET active_child_id = ? WHERE id = ?",
                (assistant_id, root_id),
            )
            self._conn.execute(
                "UPDATE conversations SET root_message_id = ?, updated_at = ? WHERE id = ?",
                (root_id, now, conversation_id),
            )
            self._conn.commit()

    def append_message(
        self,
        conversation_id: str,
        role: str,
        content: str,
        *,
        parent_id: int | None = None,
        activate: bool = True,
        metadata: Dict[str, Any] | None = None,
    ) -> int:
        now = self._now()
        metadata_json = json.dumps(metadata or {})
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO messages (conversation_id, parent_id, active_child_id, role, content, created_at, metadata)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (conversation_id, parent_id, None, role, content, now, metadata_json),
            )
            message_id = self._conn.execute("SELECT last_insert_rowid()").fetchone()[0]
            if activate:
                if parent_id is None:
                    self._conn.execute(
                        "UPDATE conversations SET root_message_id = ?, updated_at = ? WHERE id = ?",
                        (message_id, now, conversation_id),
                    )
                else:
                    self._conn.execute(
                        "UPDATE messages SET active_child_id = ? WHERE id = ?",
                        (message_id, parent_id),
                    )
            self._conn.execute(
                "UPDATE conversations SET updated_at = ? WHERE id = ?",
                (now, conversation_id),
            )
            self._conn.commit()
            return message_id

    def trim_messages_from_index(self, conversation_id: str, message_index: int) -> None:
        if message_index < 0:
            raise ValueError("Message index must be non-negative")
        with self._lock:
            cursor = self._conn.execute(
                """
                SELECT id FROM messages
                WHERE conversation_id = ?
                ORDER BY id
                LIMIT 1 OFFSET ?
                """,
                (conversation_id, message_index),
            )
            row = cursor.fetchone()
            if not row:
                raise ValueError("Message index is out of range")
            cutoff_id = row["id"]
            now = self._now()
            self._conn.execute(
                "DELETE FROM messages WHERE conversation_id = ? AND id >= ?",
                (conversation_id, cutoff_id),
            )
            self._conn.execute(
                "UPDATE conversations SET updated_at = ? WHERE id = ?",
                (now, conversation_id),
            )
            self._conn.commit()

    def set_search_agent_enabled(self, conversation_id: str, enabled: bool) -> None:
        now = self._now()
        self._execute(
            "UPDATE conversations SET search_agent_enabled = ?, updated_at = ? WHERE id = ?",
            (1 if enabled else 0, now, conversation_id),
        )

    def interrupt_last_assistant(self, conversation_id: str, spoken_text: str) -> None:
        """Truncate or remove the last assistant message after an interruption."""
        normalized = (spoken_text or "").strip()
        conversation = self.get_conversation(conversation_id)
        if not conversation:
            raise ValueError("Conversation not found")
        target = next(
            (msg for msg in reversed(conversation["messages"]) if msg.role == "assistant"),
            None,
        )
        if not target:
            raise ValueError("No assistant message to interrupt")
        message_id = target.id
        parent_id = target.parent_id
        word_count = len(normalized.split())
        now = self._now()
        with self._lock:
            if word_count < 5:
                self._conn.execute(
                    "DELETE FROM messages WHERE id = ? AND conversation_id = ?",
                    (message_id, conversation_id),
                )
                if parent_id is not None:
                    self._conn.execute(
                        "UPDATE messages SET active_child_id = NULL WHERE id = ?",
                        (parent_id,),
                    )
            else:
                truncated = f"{normalized}..."
                self._conn.execute(
                    "UPDATE messages SET content = ? WHERE id = ? AND conversation_id = ?",
                    (truncated, message_id, conversation_id),
                )
            self._conn.execute(
                "UPDATE conversations SET updated_at = ? WHERE id = ?",
                (now, conversation_id),
            )
            self._conn.commit()

    def select_user_message(self, conversation_id: str, message_id: int) -> None:
        row = self._conn.execute(
            """
            SELECT id, parent_id, role
            FROM messages
            WHERE id = ? AND conversation_id = ?
            """,
            (message_id, conversation_id),
        ).fetchone()
        if not row:
            raise ValueError("Message not found")
        if row["role"] != "user":
            raise ValueError("Only user messages can be selected")
        now = self._now()
        with self._lock:
            if row["parent_id"] is None:
                self._conn.execute(
                    "UPDATE conversations SET root_message_id = ?, updated_at = ? WHERE id = ?",
                    (message_id, now, conversation_id),
                )
            else:
                self._conn.execute(
                    "UPDATE messages SET active_child_id = ? WHERE id = ?",
                    (message_id, row["parent_id"]),
                )
                self._conn.execute(
                    "UPDATE conversations SET updated_at = ? WHERE id = ?",
                    (now, conversation_id),
                )
            self._conn.commit()

    # Document helpers
    def add_document(
        self,
        project_id: str,
        name: str,
        original_filename: str,
        mime_type: str,
        size: int,
        content: str,
        summary: str,
        embedding: List[float],
        kb_file_id: str | None = None,
    ) -> str:
        document_id = uuid.uuid4().hex
        now = self._now()
        embedding_norm = math.sqrt(sum(value * value for value in embedding)) or 1e-8
        embedding_json = json.dumps(embedding)
        self._execute(
            """
            INSERT INTO documents (
                id, project_id, kb_file_id, name, original_filename, mime_type, size, content, summary, embedding, embedding_norm, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                document_id,
                project_id,
                kb_file_id,
                name,
                original_filename,
                mime_type,
                size,
                content,
                summary,
                embedding_json,
                embedding_norm,
                now,
                now,
            ),
        )
        return document_id

    def list_documents(self, project_id: str) -> List[dict]:
        cursor = self._conn.execute(
            """
            SELECT id, project_id, kb_file_id, name, original_filename, mime_type, size, summary, created_at, updated_at
            FROM documents
            WHERE project_id = ?
            ORDER BY updated_at DESC
            """,
            (project_id,),
        )
        return [dict(row) for row in cursor.fetchall()]

    def delete_document(self, project_id: str, document_id: str) -> None:
        self._execute(
            "DELETE FROM documents WHERE id = ? AND project_id = ?",
            (document_id, project_id),
        )

    def get_document(self, project_id: str, document_id: str) -> Optional[dict]:
        cursor = self._conn.execute(
            """
            SELECT id, project_id, kb_file_id, name, original_filename, mime_type, size, content, summary, embedding, embedding_norm, created_at, updated_at
            FROM documents
            WHERE id = ? AND project_id = ?
            """,
            (document_id, project_id),
        )
        row = cursor.fetchone()
        if not row:
            return None
        data = dict(row)
        data["embedding"] = json.loads(data["embedding"])
        return data

    def project_has_documents(self, project_id: str) -> bool:
        cursor = self._conn.execute(
            "SELECT 1 FROM document_chunks WHERE project_id = ? LIMIT 1",
            (project_id,),
        )
        if cursor.fetchone():
            return True
        cursor = self._conn.execute(
            "SELECT 1 FROM documents WHERE project_id = ? LIMIT 1",
            (project_id,),
        )
        return cursor.fetchone() is not None
    
    def update_document_summary(self, document_id: str, summary: str) -> None:
        now = self._now()
        self._execute(
            "UPDATE documents SET summary = ?, updated_at = ? WHERE id = ?",
            (summary, now, document_id),
        )

    def get_document_by_kb_file_id(self, kb_file_id: str) -> dict | None:
        cursor = self._conn.execute(
            """
            SELECT id, project_id, kb_file_id, name, original_filename, mime_type, size, content, summary, embedding, embedding_norm, created_at, updated_at
            FROM documents
            WHERE kb_file_id = ?
            """,
            (kb_file_id,),
        )
        row = cursor.fetchone()
        if not row:
            return None
        data = dict(row)
        data["embedding"] = json.loads(data["embedding"])
        return data

    def update_document_content(
        self,
        document_id: str,
        *,
        name: str,
        original_filename: str,
        mime_type: str,
        size: int,
        content: str,
        summary: str,
        embedding: List[float],
    ) -> None:
        now = self._now()
        embedding_norm = math.sqrt(sum(value * value for value in embedding)) or 1e-8
        self._execute(
            """
            UPDATE documents
            SET name = ?, original_filename = ?, mime_type = ?, size = ?, content = ?, summary = ?, embedding = ?, embedding_norm = ?, updated_at = ?
            WHERE id = ?
            """,
            (
                name,
                original_filename,
                mime_type,
                size,
                content,
                summary,
                json.dumps(embedding),
                embedding_norm,
                now,
                document_id,
            ),
        )

    def update_document_names(self, document_id: str, *, name: str, original_filename: str) -> None:
        now = self._now()
        self._execute(
            """
            UPDATE documents SET name = ?, original_filename = ?, updated_at = ? WHERE id = ?
            """,
            (name, original_filename, now, document_id),
        )

    def add_document_chunk(
        self,
        *,
        document_id: str,
        project_id: str,
        chunk_index: int,
        heading: str,
        content: str,
        summary: str,
        embedding: List[float],
    ) -> str:
        chunk_id = uuid.uuid4().hex
        now = self._now()
        embedding_norm = math.sqrt(sum(value * value for value in embedding)) or 1e-8
        self._execute(
            """
            INSERT INTO document_chunks (
                id, document_id, project_id, chunk_index, heading, content, summary, embedding, embedding_norm, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                chunk_id,
                document_id,
                project_id,
                chunk_index,
                heading,
                content,
                summary,
                json.dumps(embedding),
                embedding_norm,
                now,
                now,
            ),
        )
        return chunk_id

    def update_chunk_summary(self, chunk_id: str, summary: str) -> None:
        now = self._now()
        self._execute(
            "UPDATE document_chunks SET summary = ?, updated_at = ? WHERE id = ?",
            (summary, now, chunk_id),
        )

    def search_document_chunks(
        self, project_id: str, query_embedding: List[float], limit: int = 5
    ) -> List[dict]:
        query_norm = math.sqrt(sum(value * value for value in query_embedding)) or 1e-8
        cursor = self._conn.execute(
            """
            SELECT c.id, c.document_id, c.heading, c.content, c.summary, c.embedding, c.embedding_norm, c.updated_at,
                   d.name AS document_name
            FROM document_chunks c
            JOIN documents d ON d.id = c.document_id
            WHERE c.project_id = ?
            """,
            (project_id,),
        )
        results: List[dict] = []
        for row in cursor.fetchall():
            document_embedding = json.loads(row["embedding"])
            doc_norm = row["embedding_norm"] or 1e-8
            numerator = sum(a * b for a, b in zip(query_embedding, document_embedding))
            score = numerator / (query_norm * doc_norm)
            snippet = row["content"]
            results.append(
                {
                    "chunk_id": row["id"],
                    "document_id": row["document_id"],
                    "document_name": row["document_name"],
                    "heading": row["heading"],
                    "score": score,
                    "snippet": snippet,
                    "summary": row["summary"],
                    "updated_at": row["updated_at"],
                }
        )
        results.sort(key=lambda item: item["score"], reverse=True)
        return results[:limit]

    def search_documents(
        self, project_id: str, query_embedding: List[float], limit: int = 5
    ) -> List[dict]:
        query_norm = math.sqrt(sum(value * value for value in query_embedding)) or 1e-8
        cursor = self._conn.execute(
            """
            SELECT id, name, summary, content, embedding, embedding_norm, updated_at
            FROM documents
            WHERE project_id = ?
            """,
            (project_id,),
        )
        results: List[dict] = []
        for row in cursor.fetchall():
            document_embedding = json.loads(row["embedding"])
            doc_norm = row["embedding_norm"] or 1e-8
            numerator = sum(a * b for a, b in zip(query_embedding, document_embedding))
            score = numerator / (query_norm * doc_norm)
            snippet = row["content"]
            results.append(
                {
                    "document_id": row["id"],
                    "name": row["name"],
                    "summary": row["summary"],
                    "score": score,
                    "snippet": snippet,
                    "updated_at": row["updated_at"],
                }
            )
        results.sort(key=lambda item: item["score"], reverse=True)
        return results[:limit]

    def list_document_chunks(self, document_id: str) -> List[dict]:
        cursor = self._conn.execute(
            """
            SELECT id, document_id, project_id, chunk_index, heading, content, summary, updated_at
            FROM document_chunks
            WHERE document_id = ?
            ORDER BY chunk_index
            """,
            (document_id,),
        )
        return [dict(row) for row in cursor.fetchall()]

    def delete_document_chunks(self, document_id: str) -> None:
        self._execute("DELETE FROM document_chunks WHERE document_id = ?", (document_id,))

    def unlink_kb_file(self, kb_file_id: str) -> None:
        self._execute("UPDATE documents SET kb_file_id = NULL WHERE kb_file_id = ?", (kb_file_id,))

    def delete_project(self, project_id: str) -> None:
        with self._lock:
            self._conn.execute("DELETE FROM document_chunks WHERE project_id = ?", (project_id,))
            self._conn.execute("DELETE FROM documents WHERE project_id = ?", (project_id,))
            self._conn.execute("DELETE FROM conversations WHERE project_id = ?", (project_id,))
            self._conn.execute("DELETE FROM projects WHERE id = ?", (project_id,))
            self._conn.commit()

    # Knowledge base files
    def _ensure_kb_tables(self) -> None:
        with self._conn:
            self._conn.execute(
                """
                CREATE TABLE IF NOT EXISTS kb_files (
                    id TEXT PRIMARY KEY,
                    project_id TEXT NOT NULL,
                    path TEXT NOT NULL,
                    md5 TEXT NOT NULL,
                    size INTEGER NOT NULL,
                    content BLOB NOT NULL,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE CASCADE
                );
                """
            )
            self._conn.execute(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS idx_kb_files_project_path
                    ON kb_files(project_id, path);
                """
            )
            self._conn.execute(
                """
                CREATE INDEX IF NOT EXISTS idx_kb_files_project
                    ON kb_files(project_id);
                """
            )

    def _ensure_kb_link_column(self) -> None:
        cursor = self._conn.execute("PRAGMA table_info(documents)")
        columns = {row["name"] for row in cursor.fetchall()}
        if "kb_file_id" not in columns:
            self._conn.execute("ALTER TABLE documents ADD COLUMN kb_file_id TEXT")
            self._conn.commit()

    def list_kb_files(self, project_id: str) -> List[dict]:
        cursor = self._conn.execute(
            """
            SELECT id, project_id, path, md5, size, created_at, updated_at
            FROM kb_files
            WHERE project_id = ?
            ORDER BY path COLLATE NOCASE
            """,
            (project_id,),
        )
        return [dict(row) for row in cursor.fetchall()]

    def get_kb_file(self, project_id: str, file_id: str) -> dict | None:
        cursor = self._conn.execute(
            """
            SELECT id, project_id, path, md5, size, content, created_at, updated_at
            FROM kb_files
            WHERE id = ? AND project_id = ?
            """,
            (file_id, project_id),
        )
        row = cursor.fetchone()
        if not row:
            return None
        return dict(row)

    def get_kb_file_by_id(self, file_id: str) -> dict | None:
        cursor = self._conn.execute(
            "SELECT id, project_id, path, md5, size, content, created_at, updated_at FROM kb_files WHERE id = ?",
            (file_id,),
        )
        row = cursor.fetchone()
        if not row:
            return None
        return dict(row)

    def get_kb_file_by_path(self, project_id: str, path: str) -> dict | None:
        cursor = self._conn.execute(
            """
            SELECT id, project_id, path, md5, size, content, created_at, updated_at
            FROM kb_files
            WHERE project_id = ? AND path = ?
            """,
            (project_id, path),
        )
        row = cursor.fetchone()
        if not row:
            return None
        return dict(row)

    def create_kb_file(self, project_id: str, path: str, md5: str, content: bytes, size: int) -> str:
        file_id = uuid.uuid4().hex
        now = self._now()
        self._execute(
            """
            INSERT INTO kb_files (id, project_id, path, md5, size, content, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (file_id, project_id, path, md5, size, sqlite3.Binary(content), now, now),
        )
        return file_id

    def update_kb_file(
        self,
        file_id: str,
        project_id: str,
        *,
        path: str | None,
        md5: str,
        content: bytes,
        size: int,
    ) -> None:
        now = self._now()
        self._execute(
            """
            UPDATE kb_files
            SET path = COALESCE(?, path), md5 = ?, size = ?, content = ?, updated_at = ?
            WHERE id = ? AND project_id = ?
            """,
            (path, md5, size, sqlite3.Binary(content), now, file_id, project_id),
        )

    def delete_kb_file(self, project_id: str, file_id: str) -> None:
        self._execute("DELETE FROM kb_files WHERE id = ? AND project_id = ?", (file_id, project_id))
