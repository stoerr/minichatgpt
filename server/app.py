from __future__ import annotations

#!/usr/bin/env python3
from contextlib import asynccontextmanager
import json
import logging
from datetime import datetime, timezone
from pathlib import Path, PurePosixPath
from typing import Callable, List
import os
import textwrap
import threading
import uuid
import base64
import hashlib
import secrets

from fastapi import Depends, FastAPI, File, Form, HTTPException, Query, Request, UploadFile, status
from fastapi.responses import FileResponse, Response
from fastapi.staticfiles import StaticFiles

from .auth import enforce_token, enforce_sync_token
from .config import AppConfig, load_config
from .database import DEFAULT_PROJECT_ID, Database
from .openai_client import (
    ChatModel,
    EmbeddingClient,
    DocumentSummarizer,
    build_chat_model,
    build_embedding_client,
    build_document_summarizer,
    run_search_agent,
    synthesize_speech,
    transcribe_audio,
    OpenAIChatModel,
)
from .document_processing import chunk_document
from .schemas import (
    ChatRequest,
    ChatResponse,
    CanvasState,
    CanvasUpdateRequest,
    ConversationDetail,
    ConversationSummary,
    DocumentSummary,
    DocumentChunk,
    DocumentDetail,
    SyncFileCreate,
    SyncFileDetail,
    SyncFileMeta,
    SyncFileUpdate,
    MoveConversation,
    MessagePayload,
    MessageBranchSelect,
    ProjectPayload,
    ProjectUpsert,
    RenameConversation,
    InterruptAssistantRequest,
    SearchAgentStatus,
    SearchAgentToggle,
    TextToSpeechRequest,
)


logger = logging.getLogger(__name__)


def create_app(config_path: str | Path | None = None) -> FastAPI:
    config = load_config(config_path)
    database = Database(config.server.database_path)
    chat_model = build_chat_model(config)
    embedding_client = build_embedding_client(config)
    document_summarizer = build_document_summarizer(config)
    logger = logging.getLogger(__name__)

    def current_datetime_string() -> str:
        return (
            datetime.now()
            .astimezone()
            .replace(second=0, microsecond=0)
            .isoformat(timespec="minutes")
        )

    def perform_transcription(
        file_bytes: bytes, filename: str, content_type: str, prompt: str
    ) -> str:
        return transcribe_audio(config, file_bytes, filename, content_type, prompt)

    def perform_tts(text: str) -> tuple[bytes, str]:
        return synthesize_speech(config, text)

    def perform_search_agent(prompt: str) -> str:
        return run_search_agent(config, prompt)

    static_directory = config.server.static_dir
    static_directory.mkdir(parents=True, exist_ok=True)

    @asynccontextmanager
    async def lifespan(_: FastAPI):
        database.init_schema()
        yield
        database.close()

    app = FastAPI(title="MiniChatGPT", version="0.1.0", lifespan=lifespan)

    app.mount("/static", StaticFiles(directory=static_directory), name="static")

    @app.middleware("http")
    async def add_no_cache_headers(request: Request, call_next: Callable) -> Response:
        response = await call_next(request)
        if "cache-control" not in response.headers:
            response.headers["Cache-Control"] = "no-store"
            response.headers["Pragma"] = "no-cache"
            response.headers["Expires"] = "0"
        return response

    # Request / Response logger middleware
    import asyncio

    def _redact_headers(headers: dict) -> dict:
        redacted: dict = {}
        for k, v in headers.items():
            lk = k.lower()
            if lk in ("authorization", "x-app-token", "cookie", "set-cookie"):
                redacted[k] = "<REDACTED>"
            else:
                redacted[k] = v
        return redacted

    def _is_text_content(content_type: str | None) -> bool:
        if not content_type:
            return True
        ct = content_type.split(";", 1)[0].strip().lower()
        return ct.startswith("text/") or ct in (
            "application/json",
            "application/javascript",
            "application/x-www-form-urlencoded",
        )

    def _make_log_bytes(meta: dict, body: bytes, content_type: str | None) -> bytes:
        """Return a pretty-printed JSON bytes payload for the log file.

        The JSON contains metadata (timestamp, id, method, path, query, status/content_type)
        and either `body` (decoded UTF-8 with replacement on errors) for text content or
        `body_base64` for binary content. Headers are intentionally omitted.
        """
        payload = dict(meta)  # copy
        payload["content_length"] = len(body)
        if _is_text_content(content_type):
            try:
                text = body.decode("utf-8")
            except Exception:
                text = body.decode("utf-8", errors="replace")
            payload["body"] = text
        else:
            payload["body_base64"] = base64.b64encode(body).decode("ascii")

        return (json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8")

    @app.middleware("http")
    async def request_response_logger(request: Request, call_next: Callable) -> Response:
        log_dir_env = os.getenv("REQUEST_LOG_DIR")
        if not log_dir_env:
            return await call_next(request)

        log_dir = Path(log_dir_env)
        try:
            log_dir.mkdir(parents=True, exist_ok=True)
        except Exception:
            logger.exception("Unable to create request log directory: %s", log_dir)
            return await call_next(request)

        # timestamp + short id to avoid collisions
        ts = datetime.now(timezone.utc).astimezone().strftime("%Y%m%dT%H%M%S")
        rid = uuid.uuid4().hex[:8]
        base = f"{ts}-{rid}"
        req_path = log_dir / f"{base}-req.json"
        resp_path = log_dir / f"{base}-resp.json"

        # capture request body
        try:
            body_bytes = await request.body()
        except Exception:
            body_bytes = b""

        # recreate request for downstream
        async def receive() -> dict:
            return {"type": "http.request", "body": body_bytes, "more_body": False}

        wrapped_request = Request(request.scope, receive)

        # call downstream and capture response body
        try:
            response = await call_next(wrapped_request)
        except Exception:
            # ensure we still log the request even if handler raises
            response = Response(status_code=500, content=b"Internal Server Error")

        # collect response body from iterator
        resp_bytes = b""
        try:
            # response.body_iterator may be an async iterator
            async for chunk in response.body_iterator:  # type: ignore[attr-defined]
                resp_bytes += chunk
        except Exception:
            # fallback: try to read .body if present
            try:
                resp_bytes = getattr(response, "body", b"") or b""
            except Exception:
                resp_bytes = b""

        # rebuild response to return to client
        new_response = Response(
            content=resp_bytes,
            status_code=response.status_code,
            headers=dict(response.headers),
            media_type=response.media_type,
        )

        # metadata
        req_meta = {
            "timestamp": datetime.now(timezone.utc).astimezone().isoformat(),
            "id": rid,
            "method": request.method,
            "path": str(request.url.path),
            "query": str(request.url.query),
            "content_type": request.headers.get("content-type"),
        }
        resp_meta = {
            "timestamp": datetime.now(timezone.utc).astimezone().isoformat(),
            "id": rid,
            "status": response.status_code,
            "content_type": response.headers.get("content-type"),
        }

        loop = asyncio.get_running_loop()
        try:
            req_bytes = _make_log_bytes(req_meta, body_bytes, req_meta.get("content_type"))
            resp_bytes_out = _make_log_bytes(resp_meta, resp_bytes, resp_meta.get("content_type"))

            await loop.run_in_executor(None, lambda: req_path.write_bytes(req_bytes))
            await loop.run_in_executor(None, lambda: resp_path.write_bytes(resp_bytes_out))
        except Exception:
            logger.exception("Failed to write request/response logs for %s", base)

        return new_response

    def get_config() -> AppConfig:
        return config

    def get_db() -> Database:
        return database

    def get_chat_model() -> ChatModel:
        return chat_model

    def get_embedder() -> EmbeddingClient | None:
        return embedding_client

    def get_summarizer() -> DocumentSummarizer | None:
        return document_summarizer

    def get_transcriber() -> Callable[[bytes, str, str, str], str]:
        return perform_transcription

    def get_tts_generator() -> Callable[[str], tuple[bytes, str]]:
        return perform_tts

    search_agent_executor: Callable[[str], str] | None = None
    if config.openai.api_key:
        search_agent_executor = perform_search_agent

    def get_search_agent() -> Callable[[str], str] | None:
        return search_agent_executor

    def summarize_messages(messages: list[dict], model: ChatModel) -> str:
        if not messages:
            return "Let me summarize our previous conversation:\nThere was no prior discussion."
        instructions = textwrap.dedent(
            """
            Summarize the key decisions, questions, and action items from this conversation.
            Be concise (<= 6 bullet points or short sentences) and keep important context.
            """
        ).strip()
        summary_prompt = messages + [{"role": "user", "content": instructions}]
        summary_body = model.generate_reply(summary_prompt).strip()
        prefix = "Let me summarize our previous conversation:\n"
        if not summary_body:
            summary_body = "We didn't cover anything substantive."
        normalized = summary_body.lower()
        if not normalized.startswith("let me summarize our previous conversation:"):
            summary_body = prefix + summary_body.lstrip()
        elif not summary_body.startswith(prefix):
            # enforce canonical capitalization/newline
            rest = summary_body.split(":", 1)[-1].lstrip() if ":" in summary_body else summary_body
            summary_body = prefix + rest
        return summary_body

    def require_auth(
        request: Request, cfg: AppConfig = Depends(get_config)
    ) -> None:  # pragma: no cover - thin wiring
        enforce_token(request, cfg.auth.password)

    def require_sync_auth(request: Request, cfg: AppConfig = Depends(get_config)) -> None:
        enforce_sync_token(request, cfg.sync.token)

    def require_embedding_client(
        embedder: EmbeddingClient | None = Depends(get_embedder),
    ) -> EmbeddingClient:
        if embedder is None:
            raise HTTPException(
                status_code=400,
                detail="Document store requires a configured OpenAI API key for embeddings.",
            )
        return embedder

    def serialize_summary(conversation: dict) -> ConversationSummary:
        return ConversationSummary(
            id=conversation["id"],
            title=conversation["title"],
            project_id=conversation["project_id"],
            created_at=conversation["created_at"],
            updated_at=conversation["updated_at"],
            search_agent_enabled=bool(conversation.get("search_agent_enabled")),
        )

    def serialize_detail(conversation: dict) -> ConversationDetail:
        summary = serialize_summary(conversation)
        return ConversationDetail(
            id=summary.id,
            title=summary.title,
            project_id=summary.project_id,
            created_at=summary.created_at,
            updated_at=summary.updated_at,
            search_agent_enabled=summary.search_agent_enabled,
            messages=[MessagePayload(**msg.to_dict()) for msg in conversation["messages"]],
            canvas_markdown=conversation.get("canvas_markdown", ""),
            canvas_updated_at=conversation.get("canvas_updated_at"),
            canvas_updated_by=conversation.get("canvas_updated_by"),
        )

    def serialize_project(project: dict) -> ProjectPayload:
        return ProjectPayload(
            id=project["id"],
            name=project["name"],
            description=project["description"],
            notes=project.get("notes", ""),
            system_prompt=project["system_prompt"],
            is_default=project["is_default"],
            created_at=project["created_at"],
            updated_at=project["updated_at"],
        )

    def serialize_document(document: dict) -> DocumentSummary:
        return DocumentSummary(
            id=document["id"],
            project_id=document["project_id"],
            name=document["name"],
            original_filename=document["original_filename"],
            mime_type=document["mime_type"],
            size=document["size"],
            summary=document.get("summary", ""),
            created_at=document["created_at"],
            updated_at=document["updated_at"],
        )

    def serialize_document_detail(document: dict) -> DocumentDetail:
        summary = serialize_document(document)
        payload = summary.model_dump()
        payload["content"] = document.get("content", "")
        return DocumentDetail(**payload)

    def seed_datetime_tool_call(db: Database, conversation_id: str) -> None:
        tool_call_id = f"call_{uuid.uuid4().hex}"
        tool_metadata = {
            "tool_calls": [
                {
                    "id": tool_call_id,
                    "type": "function",
                    "function": {"name": "current_datetime", "arguments": "{}"},
                }
            ]
        }
        assistant_id = db.append_message(conversation_id, "assistant", "", metadata=tool_metadata)
        db.append_message(
            conversation_id,
            "tool",
            current_datetime_string(),
            parent_id=assistant_id,
            metadata={"tool_call_id": tool_call_id, "name": "current_datetime"},
        )

    app.state.get_chat_model_dependency = get_chat_model  # type: ignore[attr-defined]
    app.state.get_db_dependency = get_db  # type: ignore[attr-defined]
    app.state.get_transcriber_dependency = get_transcriber  # type: ignore[attr-defined]
    app.state.get_tts_dependency = get_tts_generator  # type: ignore[attr-defined]
    app.state.get_embedding_dependency = get_embedder  # type: ignore[attr-defined]
    app.state.get_document_summarizer_dependency = get_summarizer  # type: ignore[attr-defined]
    app.state.get_search_agent_dependency = get_search_agent  # type: ignore[attr-defined]

    @app.get("/", response_class=FileResponse)
    def home(cfg: AppConfig = Depends(get_config)) -> FileResponse:
        index_path = cfg.server.static_dir / "index.html"
        if not index_path.exists():
            raise HTTPException(status_code=404, detail="index.html is missing from static directory")
        return FileResponse(index_path)

    @app.get("/favicon.ico", response_class=FileResponse)
    def favicon(cfg: AppConfig = Depends(get_config)) -> FileResponse:
        icon_path = cfg.server.static_dir / "favicon.ico"
        if not icon_path.exists():
            raise HTTPException(status_code=404, detail="favicon.ico not found")
        return FileResponse(icon_path)

    @app.get("/api/health")
    def health() -> dict:
        return {"status": "ok"}

    @app.get(
        "/api/conversations",
        response_model=List[ConversationSummary],
        dependencies=[Depends(require_auth)],
    )
    def conversations(
        project_id: str | None = Query(None, alias="project_id"),
        db: Database = Depends(get_db),
    ) -> List[ConversationSummary]:
        payload = db.list_conversations(project_id)
        return [serialize_summary(item) for item in payload]

    @app.get(
        "/api/conversations/{conversation_id}",
        response_model=ConversationDetail,
        dependencies=[Depends(require_auth)],
    )
    def conversation_detail(conversation_id: str, db: Database = Depends(get_db)) -> ConversationDetail:
        conversation = db.get_conversation(conversation_id)
        if not conversation:
            raise HTTPException(status_code=404, detail="Conversation not found")
        return serialize_detail(conversation)

    @app.put(
        "/api/conversations/{conversation_id}/canvas",
        response_model=CanvasState,
        dependencies=[Depends(require_auth)],
    )
    def update_canvas(
        conversation_id: str, payload: CanvasUpdateRequest, db: Database = Depends(get_db)
    ) -> CanvasState:
        conversation = db.get_conversation(conversation_id)
        if not conversation:
            raise HTTPException(status_code=404, detail="Conversation not found")
        db.update_canvas(conversation_id, payload.canvas_markdown, updated_by="user")
        updated = db.get_conversation(conversation_id)
        if not updated:
            raise HTTPException(status_code=404, detail="Conversation not found")
        return CanvasState(
            canvas_markdown=updated.get("canvas_markdown", ""),
            canvas_updated_at=updated.get("canvas_updated_at"),
            canvas_updated_by=updated.get("canvas_updated_by"),
        )

    @app.get(
        "/api/projects",
        response_model=List[ProjectPayload],
        dependencies=[Depends(require_auth)],
    )
    def list_projects(db: Database = Depends(get_db)) -> List[ProjectPayload]:
        return [serialize_project(project) for project in db.list_projects()]

    @app.post(
        "/api/projects",
        response_model=ProjectPayload,
        status_code=status.HTTP_201_CREATED,
        dependencies=[Depends(require_auth)],
    )
    def create_project(payload: ProjectUpsert, db: Database = Depends(get_db)) -> ProjectPayload:
        name = payload.name.strip()
        if not name:
            raise HTTPException(status_code=400, detail="Project name cannot be empty")
        project_id = db.create_project(
            name,
            payload.description or "",
            payload.notes or "",
            payload.system_prompt or "",
        )
        project = db.get_project(project_id)
        if not project:
            raise HTTPException(status_code=500, detail="Unable to load created project")
        return serialize_project(project)

    @app.get(
        "/api/projects/{project_id}",
        response_model=ProjectPayload,
        dependencies=[Depends(require_auth)],
    )
    def project_detail(project_id: str, db: Database = Depends(get_db)) -> ProjectPayload:
        project = db.get_project(project_id)
        if not project:
            raise HTTPException(status_code=404, detail="Project not found")
        return serialize_project(project)

    @app.delete(
        "/api/projects/{project_id}",
        status_code=status.HTTP_204_NO_CONTENT,
        dependencies=[Depends(require_auth)],
    )
    def delete_project(project_id: str, db: Database = Depends(get_db)) -> None:
        project = db.get_project(project_id)
        if not project:
            raise HTTPException(status_code=404, detail="Project not found")
        if project["is_default"]:
            raise HTTPException(status_code=400, detail="Default project cannot be deleted")
        db.delete_project(project_id)

    @app.get(
        "/api/projects/{project_id}/documents",
        response_model=List[DocumentSummary],
        dependencies=[Depends(require_auth)],
    )
    def list_project_documents(project_id: str, db: Database = Depends(get_db)) -> List[DocumentSummary]:
        if not db.get_project(project_id):
            raise HTTPException(status_code=404, detail="Project not found")
        documents = db.list_documents(project_id)
        return [serialize_document(doc) for doc in documents]

    @app.get(
        "/api/projects/{project_id}/documents/{document_id}",
        response_model=DocumentDetail,
        dependencies=[Depends(require_auth)],
    )
    def document_detail(
        project_id: str,
        document_id: str,
        db: Database = Depends(get_db),
    ) -> DocumentDetail:
        if not db.get_project(project_id):
            raise HTTPException(status_code=404, detail="Project not found")
        document = db.get_document(project_id, document_id)
        if not document:
            raise HTTPException(status_code=404, detail="Document not found")
        return serialize_document_detail(document)

    @app.get(
        "/api/projects/{project_id}/documents/{document_id}/chunks",
        response_model=List[DocumentChunk],
        dependencies=[Depends(require_auth)],
    )
    def document_chunks(
        project_id: str,
        document_id: str,
        db: Database = Depends(get_db),
    ) -> List[DocumentChunk]:
        if not db.get_project(project_id):
            raise HTTPException(status_code=404, detail="Project not found")
        document = db.get_document(project_id, document_id)
        if not document:
            raise HTTPException(status_code=404, detail="Document not found")
        chunks = db.list_document_chunks(document_id)
        return [DocumentChunk(**chunk) for chunk in chunks]

    @app.post(
        "/api/projects/{project_id}/documents",
        response_model=DocumentSummary,
        status_code=status.HTTP_201_CREATED,
        dependencies=[Depends(require_auth)],
    )
    async def upload_document(
        project_id: str,
        file: UploadFile = File(...),
        db: Database = Depends(get_db),
        embedder: EmbeddingClient = Depends(require_embedding_client),
        summarizer: DocumentSummarizer | None = Depends(get_summarizer),
        cfg: AppConfig = Depends(get_config),
    ) -> DocumentSummary:
        project = db.get_project(project_id)
        if not project:
            raise HTTPException(status_code=404, detail="Project not found")
        payload = await file.read()
        if not payload:
            raise HTTPException(status_code=400, detail="Document is empty")
        if len(payload) > cfg.sync.max_file_bytes:
            raise HTTPException(
                status_code=status.HTTP_413_CONTENT_TOO_LARGE,
                detail="File too large",
            )
        safe_name = (file.filename or "Document").strip() or "Document"
        kb_path = _ensure_unique_kb_path(project_id, _sanitize_filename(safe_name), db)
        md5 = hashlib.md5(payload).hexdigest()
        size_bytes = len(payload)
        kb_file_id = db.create_kb_file(project_id, kb_path, md5, payload, size_bytes)
        doc_id = upsert_synced_document(
            project_id=project_id,
            kb_file_id=kb_file_id,
            path=kb_path,
            content_bytes=payload,
            embedder=embedder,
            summarizer=summarizer,
            db=db,
        )
        document = db.get_document(project_id, doc_id)
        if not document:
            raise HTTPException(status_code=500, detail="Unable to load saved document")
        return serialize_document(document)

    @app.delete(
        "/api/projects/{project_id}/documents/{document_id}",
        status_code=status.HTTP_204_NO_CONTENT,
        dependencies=[Depends(require_auth)],
    )
    def delete_document(
        project_id: str,
        document_id: str,
        db: Database = Depends(get_db),
    ) -> None:
        if not db.get_project(project_id):
            raise HTTPException(status_code=404, detail="Project not found")
        document = db.get_document(project_id, document_id)
        if not document:
            raise HTTPException(status_code=404, detail="Document not found")
        kb_file_id = document.get("kb_file_id")
        db.delete_document(project_id, document_id)
        if kb_file_id:
            db.delete_kb_file(project_id, kb_file_id)

    def _normalize_sync_path(raw_path: str) -> str:
        if not raw_path or not raw_path.strip():
            raise HTTPException(status_code=400, detail="Path is required")
        candidate = PurePosixPath(raw_path.strip())
        if candidate.is_absolute() or ".." in candidate.parts:
            raise HTTPException(
                status_code=400, detail="Path must be relative and must not traverse directories"
            )
        normalized = str(candidate)
        if normalized in (".", ""):
            raise HTTPException(status_code=400, detail="Invalid path")
        return normalized

    def _sanitize_filename(name: str) -> str:
        cleaned = name.strip() or "file"
        # discard any path components
        cleaned = cleaned.replace("\\", "/").split("/")[-1]
        return cleaned or "file"

    def _ensure_unique_kb_path(project_id: str, desired: str, db: Database) -> str:
        base = PurePosixPath(desired)
        stem = base.stem or "file"
        suffix = base.suffix
        candidate = str(base)
        counter = 1
        while db.get_kb_file_by_path(project_id, candidate):
            candidate = f"{stem}-{counter}{suffix}"
            counter += 1
        return candidate

    def _decode_content(content_base64: str) -> bytes:
        try:
            return base64.b64decode(content_base64.encode("utf-8"), validate=True)
        except Exception:
            raise HTTPException(status_code=400, detail="Invalid base64 content")

    def _verify_md5(content: bytes, provided: str) -> str:
        digest = hashlib.md5(content).hexdigest()
        if provided and not secrets.compare_digest(digest, provided):
            raise HTTPException(status_code=400, detail="MD5 hash does not match content")
        return digest

    def _decode_bytes_to_text(payload: bytes) -> str:
        try:
            return payload.decode("utf-8")
        except UnicodeDecodeError:
            return payload.decode("utf-8", errors="ignore")

    def _ensure_project_exists(project_id: str, db: Database) -> None:
        if not db.get_project(project_id):
            raise HTTPException(status_code=404, detail="Project not found")

    def _enforce_size_limit(content: bytes, cfg: AppConfig) -> None:
        if len(content) > cfg.sync.max_file_bytes:
            raise HTTPException(
                status_code=status.HTTP_413_CONTENT_TOO_LARGE, detail="File too large"
            )

    def upsert_synced_document(
        *,
        project_id: str,
        kb_file_id: str,
        path: str,
        content_bytes: bytes,
        embedder: EmbeddingClient,
        summarizer: DocumentSummarizer | None,
        db: Database,
    ) -> str:
        text_content = _decode_bytes_to_text(content_bytes)
        normalized = text_content.strip()
        if not normalized:
            raise HTTPException(status_code=400, detail="Document must contain readable text")
        chunks = chunk_document(text_content)
        if not chunks:
            chunks = [
                {
                    "heading": "Document",
                    "content": normalized,
                    "summary": normalized[:200],
                }
            ]
        document_summary = chunks[0]["summary"] or normalized[:200]
        embedding = embedder.embed(normalized)
        existing_doc = db.get_document_by_kb_file_id(kb_file_id)
        doc_name = path[:120] or "Document"
        original_filename = Path(path).name or doc_name
        if existing_doc:
            doc_id = existing_doc["id"]
            db.update_document_content(
                doc_id,
                name=doc_name,
                original_filename=original_filename,
                mime_type="text/plain",
                size=len(content_bytes),
                content=text_content,
                summary=document_summary,
                embedding=embedding,
            )
            db.delete_document_chunks(doc_id)
        else:
            doc_id = db.add_document(
                project_id,
                doc_name,
                original_filename,
                "text/plain",
                len(content_bytes),
                text_content,
                document_summary,
                embedding,
                kb_file_id=kb_file_id,
            )

        chunk_records: list[dict] = []
        for index, chunk in enumerate(chunks):
            chunk_embedding = embedder.embed(chunk["content"])
            chunk_id = db.add_document_chunk(
                document_id=doc_id,
                project_id=project_id,
                chunk_index=index,
                heading=chunk["heading"],
                content=chunk["content"],
                summary=chunk["summary"],
                embedding=chunk_embedding,
            )
            chunk_records.append({"chunk_id": chunk_id, "content": chunk["content"]})

        if summarizer:
            def background_task() -> None:
                try:
                    doc_summary = summarizer.summarize(text_content)
                    if doc_summary:
                        db.update_document_summary(doc_id, doc_summary)
                    for record in chunk_records:
                        chunk_summary = summarizer.summarize(record["content"])
                        if chunk_summary:
                            db.update_chunk_summary(record["chunk_id"], chunk_summary)
                except Exception:
                    logger.exception("Summarization failed for document %s", doc_id)

            threading.Thread(target=background_task, daemon=True).start()

        return doc_id

    @app.get(
        "/api/projects/{project_id}/files",
        response_model=List[SyncFileMeta],
        dependencies=[Depends(require_sync_auth)],
    )
    def list_sync_files(
        project_id: str,
        db: Database = Depends(get_db),
    ) -> List[SyncFileMeta]:
        _ensure_project_exists(project_id, db)
        files = db.list_kb_files(project_id)
        return [
            SyncFileMeta(
                id=item["id"],
                path=item["path"],
                md5=item["md5"],
                size=item["size"],
                updated_at=item["updated_at"],
            )
            for item in files
        ]

    @app.get(
        "/api/projects/{project_id}/files/{file_id}",
        response_model=SyncFileDetail,
        dependencies=[Depends(require_sync_auth)],
    )
    def get_sync_file(
        project_id: str,
        file_id: str,
        include_content: bool = Query(default=True, alias="content"),
        db: Database = Depends(get_db),
    ) -> SyncFileDetail:
        _ensure_project_exists(project_id, db)
        record = db.get_kb_file(project_id, file_id)
        if not record:
            raise HTTPException(status_code=404, detail="File not found")
        content_base64 = "" if not include_content else base64.b64encode(record["content"]).decode("utf-8")
        return SyncFileDetail(
            id=record["id"],
            path=record["path"],
            md5=record["md5"],
            size=record["size"],
            updated_at=record["updated_at"],
            content_base64=content_base64,
        )

    @app.post(
        "/api/projects/{project_id}/files",
        response_model=SyncFileMeta,
        status_code=status.HTTP_201_CREATED,
        dependencies=[Depends(require_sync_auth)],
    )
    def create_sync_file(
        project_id: str,
        payload: SyncFileCreate,
        db: Database = Depends(get_db),
        cfg: AppConfig = Depends(get_config),
        embedder: EmbeddingClient = Depends(require_embedding_client),
        summarizer: DocumentSummarizer | None = Depends(get_summarizer),
    ) -> SyncFileMeta:
        _ensure_project_exists(project_id, db)
        normalized_path = _normalize_sync_path(payload.path)
        if db.get_kb_file_by_path(project_id, normalized_path):
            raise HTTPException(status_code=409, detail="File with this path already exists")
        content_bytes = _decode_content(payload.content_base64)
        _enforce_size_limit(content_bytes, cfg)
        digest = _verify_md5(content_bytes, payload.md5)
        size = len(content_bytes)
        file_id = db.create_kb_file(project_id, normalized_path, digest, content_bytes, size)
        # sync into document store
        upsert_synced_document(
            project_id=project_id,
            kb_file_id=file_id,
            path=normalized_path,
            content_bytes=content_bytes,
            embedder=embedder,
            summarizer=summarizer,
            db=db,
        )
        created = db.get_kb_file(project_id, file_id)
        return SyncFileMeta(
            id=file_id,
            path=normalized_path,
            md5=digest,
            size=size,
            updated_at=created["updated_at"] if created else datetime.now(timezone.utc).isoformat(),
        )

    @app.put(
        "/api/projects/{project_id}/files/{file_id}",
        response_model=SyncFileMeta,
        dependencies=[Depends(require_sync_auth)],
    )
    def update_sync_file(
        project_id: str,
        file_id: str,
        payload: SyncFileUpdate,
        db: Database = Depends(get_db),
        cfg: AppConfig = Depends(get_config),
        embedder: EmbeddingClient = Depends(require_embedding_client),
        summarizer: DocumentSummarizer | None = Depends(get_summarizer),
    ) -> SyncFileMeta:
        _ensure_project_exists(project_id, db)
        existing = db.get_kb_file(project_id, file_id)
        if not existing:
            raise HTTPException(status_code=404, detail="File not found")
        if payload.path is None and payload.content_base64 is None and payload.md5 is None:
            raise HTTPException(status_code=400, detail="No changes supplied")
        new_path = _normalize_sync_path(payload.path) if payload.path else None
        if new_path:
            other = db.get_kb_file_by_path(project_id, new_path)
            if other and other["id"] != file_id:
                raise HTTPException(status_code=409, detail="File with this path already exists")
        content_changed = payload.content_base64 is not None
        if content_changed:
            content_bytes = _decode_content(payload.content_base64 or "")
            _enforce_size_limit(content_bytes, cfg)
            digest = _verify_md5(content_bytes, payload.md5 or "")
            size = len(content_bytes)
            db.update_kb_file(
                file_id, project_id, path=new_path, md5=digest, content=content_bytes, size=size
            )
            upsert_synced_document(
                project_id=project_id,
                kb_file_id=file_id,
                path=new_path or existing["path"],
                content_bytes=content_bytes,
                embedder=embedder,
                summarizer=summarizer,
                db=db,
            )
        else:
            # rename-only: validate md5 if provided
            existing_digest = hashlib.md5(existing["content"]).hexdigest()
            if payload.md5 and not secrets.compare_digest(payload.md5, existing_digest):
                raise HTTPException(status_code=400, detail="MD5 hash does not match existing content")
            db.update_kb_file(
                file_id,
                project_id,
                path=new_path,
                md5=existing_digest,
                content=existing["content"],
                size=existing["size"],
            )
            linked_doc = db.get_document_by_kb_file_id(file_id)
            if linked_doc:
                name = (new_path or existing["path"])[:120]
                original_filename = Path(new_path or existing["path"]).name
                db.update_document_names(linked_doc["id"], name=name, original_filename=original_filename)

        updated = db.get_kb_file(project_id, file_id)
        return SyncFileMeta(
            id=file_id,
            path=new_path or existing["path"],
            md5=updated["md5"],
            size=updated["size"],
            updated_at=updated["updated_at"] if updated else datetime.now(timezone.utc).isoformat(),
        )

    @app.delete(
        "/api/projects/{project_id}/files/{file_id}",
        status_code=status.HTTP_204_NO_CONTENT,
        dependencies=[Depends(require_sync_auth)],
    )
    def delete_sync_file(
        project_id: str,
        file_id: str,
        db: Database = Depends(get_db),
    ) -> Response:
        _ensure_project_exists(project_id, db)
        existing = db.get_kb_file(project_id, file_id)
        if not existing:
            raise HTTPException(status_code=404, detail="File not found")
        linked_doc = db.get_document_by_kb_file_id(file_id)
        if linked_doc:
            db.delete_document(project_id, linked_doc["id"])
        db.delete_kb_file(project_id, file_id)
        return Response(status_code=status.HTTP_204_NO_CONTENT)

    @app.put(
        "/api/projects/{project_id}",
        response_model=ProjectPayload,
        dependencies=[Depends(require_auth)],
    )
    def update_project(
        project_id: str,
        payload: ProjectUpsert,
        db: Database = Depends(get_db),
    ) -> ProjectPayload:
        if not db.get_project(project_id):
            raise HTTPException(status_code=404, detail="Project not found")
        name = payload.name.strip()
        if not name:
            raise HTTPException(status_code=400, detail="Project name cannot be empty")
        db.update_project(
            project_id,
            name=name,
            description=payload.description or "",
            notes=payload.notes or "",
            system_prompt=payload.system_prompt or "",
        )
        project = db.get_project(project_id)
        if not project:
            raise HTTPException(status_code=404, detail="Project not found")
        return serialize_project(project)

    @app.post(
        "/api/conversations/{conversation_id}/rename",
        status_code=status.HTTP_204_NO_CONTENT,
        dependencies=[Depends(require_auth)],
    )
    def rename_conversation(
        conversation_id: str,
        payload: RenameConversation,
        db: Database = Depends(get_db),
    ) -> None:
        if not db.get_conversation(conversation_id):
            raise HTTPException(status_code=404, detail="Conversation not found")
        db.update_title(conversation_id, payload.title)

    @app.post(
        "/api/conversations/{conversation_id}/search-agent",
        response_model=SearchAgentStatus,
        dependencies=[Depends(require_auth)],
    )
    def toggle_search_agent(
        conversation_id: str,
        payload: SearchAgentToggle,
        db: Database = Depends(get_db),
        search_agent: Callable[[str], str] | None = Depends(get_search_agent),
    ) -> SearchAgentStatus:
        conversation = db.get_conversation(conversation_id)
        if not conversation:
            raise HTTPException(status_code=404, detail="Conversation not found")
        desired = bool(payload.enabled)
        if desired and search_agent is None:
            raise HTTPException(
                status_code=400,
                detail="Search agent is not configured",
            )
        db.set_search_agent_enabled(conversation_id, desired)
        return SearchAgentStatus(search_agent_enabled=desired)

    @app.post(
        "/api/conversations/{conversation_id}/move",
        response_model=ConversationDetail,
        dependencies=[Depends(require_auth)],
    )
    def move_conversation_endpoint(
        conversation_id: str,
        payload: MoveConversation,
        db: Database = Depends(get_db),
    ) -> ConversationDetail:
        conversation = db.get_conversation(conversation_id)
        if not conversation:
            raise HTTPException(status_code=404, detail="Conversation not found")
        target_project_id = payload.project_id.strip()
        project = db.get_project(target_project_id)
        if not project:
            raise HTTPException(status_code=404, detail="Project not found")
        db.move_conversation(conversation_id, target_project_id)
        updated = db.get_conversation(conversation_id)
        if not updated:
            raise HTTPException(status_code=404, detail="Conversation not found")
        return serialize_detail(updated)

    @app.delete(
        "/api/conversations/{conversation_id}",
        status_code=status.HTTP_204_NO_CONTENT,
        dependencies=[Depends(require_auth)],
    )
    def delete_conversation(conversation_id: str, db: Database = Depends(get_db)) -> None:
        if not db.get_conversation(conversation_id):
            raise HTTPException(status_code=404, detail="Conversation not found")
        db.delete_conversation(conversation_id)

    @app.post(
        "/api/conversations/{conversation_id}/interrupt",
        response_model=ConversationDetail,
        dependencies=[Depends(require_auth)],
    )
    def interrupt_conversation(
        conversation_id: str,
        payload: InterruptAssistantRequest,
        db: Database = Depends(get_db),
    ) -> ConversationDetail:
        if not db.get_conversation(conversation_id):
            raise HTTPException(status_code=404, detail="Conversation not found")
        try:
            db.interrupt_last_assistant(conversation_id, payload.spoken_text)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc))
        updated = db.get_conversation(conversation_id)
        if not updated:
            raise HTTPException(status_code=404, detail="Conversation not found")
        return serialize_detail(updated)

    @app.post(
        "/api/conversations/{conversation_id}/select-message",
        response_model=ConversationDetail,
        dependencies=[Depends(require_auth)],
    )
    def select_message_branch(
        conversation_id: str,
        payload: MessageBranchSelect,
        db: Database = Depends(get_db),
    ) -> ConversationDetail:
        if not db.get_conversation(conversation_id):
            raise HTTPException(status_code=404, detail="Conversation not found")
        try:
            db.select_user_message(conversation_id, payload.message_id)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc))
        updated = db.get_conversation(conversation_id)
        if not updated:
            raise HTTPException(status_code=404, detail="Conversation not found")
        return serialize_detail(updated)

    @app.post(
        "/api/chat",
        response_model=ChatResponse,
        dependencies=[Depends(require_auth)],
    )
    def chat(
        request_payload: ChatRequest,
        db: Database = Depends(get_db),
        model: ChatModel = Depends(get_chat_model),
        embedder: EmbeddingClient | None = Depends(get_embedder),
        search_agent: Callable[[str], str] | None = Depends(get_search_agent),
    ) -> ChatResponse:
        conversation_id = request_payload.conversation_id
        conversation = None
        project_id = request_payload.project_id or DEFAULT_PROJECT_ID
        edit_from_index = request_payload.edit_from_index
        edit_message_id = request_payload.edit_message_id
        if edit_message_id is not None:
            edit_from_index = None
        if (edit_from_index is not None or edit_message_id is not None) and conversation_id is None:
            raise HTTPException(status_code=400, detail="Cannot edit a message in a new conversation")
        if conversation_id:
            conversation = db.get_conversation(conversation_id)
            if not conversation:
                raise HTTPException(status_code=404, detail="Conversation not found")
            project_id = conversation["project_id"]
        else:
            title = request_payload.message.strip().split("\n", 1)[0][:80]
            project = db.get_project(project_id)
            if not project:
                raise HTTPException(status_code=404, detail="Project not found")
            conversation_id = db.create_conversation(title or "Untitled conversation", project_id)
            # Generate a concise conversation title (up to 5 words) using a low-grade model if available.
            try:
                if config.openai.api_key and config.openai.summarizer_model:
                    gen_model = OpenAIChatModel(api_key=config.openai.api_key, model=config.openai.summarizer_model)
                    # Prompt the model to return a short title (<=5 words); be strict about format.
                    prompt_messages = [
                        {"role": "system", "content": "You are a concise title generator. Produce a short, descriptive title of no more than five words (preferably 2-4). Return ONLY the title text, no surrounding punctuation or explanation."},
                        {"role": "user", "content": title or request_payload.message},
                    ]
                    generated = gen_model.generate_reply(prompt_messages).strip()
                    # Normalize and limit to 5 words
                    if generated:
                        cleaned = generated.replace('\n', ' ').strip()
                        words = cleaned.split()
                        short_title = ' '.join(words[:5])
                        if short_title:
                            db.update_title(conversation_id, short_title)
            except Exception:
                logger.exception("Failed to generate conversation title")
            seed_datetime_tool_call(db, conversation_id)
            conversation = db.get_conversation(conversation_id)

        parent_id: int | None = None
        if edit_from_index is not None or edit_message_id is not None:
            if conversation is None:
                raise HTTPException(status_code=400, detail="Conversation not found")
            if edit_message_id is not None:
                target_message = next(
                    (msg for msg in conversation["messages"] if msg.id == edit_message_id),
                    None,
                )
                if target_message is None:
                    raise HTTPException(status_code=400, detail="Edit target not found")
            else:
                if edit_from_index >= len(conversation["messages"]):
                    raise HTTPException(status_code=400, detail="Edit target is out of range")
                target_message = conversation["messages"][edit_from_index]
            if target_message.role != "user":
                raise HTTPException(status_code=400, detail="Only user messages can be edited")
            parent_id = target_message.parent_id
        elif conversation and conversation["messages"]:
            parent_id = conversation["messages"][-1].id

        project = db.get_project(project_id)
        if not project:
            raise HTTPException(status_code=404, detail="Project not found")

        if request_payload.canvas_markdown is not None:
            db.update_canvas(conversation_id, request_payload.canvas_markdown, updated_by="user")
            conversation = db.get_conversation(conversation_id)
            if conversation is None:
                raise HTTPException(status_code=404, detail="Conversation not found")

        desired_search_agent = request_payload.search_agent_enabled
        if desired_search_agent is not None:
            db.set_search_agent_enabled(conversation_id, bool(desired_search_agent))

        user_message_id = db.append_message(
            conversation_id,
            "user",
            request_payload.message,
            parent_id=parent_id,
        )
        history = db.get_conversation(conversation_id)
        if history is None:
            raise HTTPException(status_code=404, detail="Conversation not found")
        serialized_messages = [msg.to_dict(include_branch=False) for msg in history["messages"]]
        system_prompt = (project.get("system_prompt") or "").strip()
        system_messages: list[dict] = []
        if system_prompt:
            system_messages.append(
                {"role": "system", "content": system_prompt, "created_at": project["updated_at"]}
            )
        speech_system_prompt = (request_payload.speech_system_prompt or "").strip()
        if speech_system_prompt:
            system_messages.append(
                {
                    "role": "system",
                    "content": speech_system_prompt,
                    "created_at": datetime.now(timezone.utc).isoformat(),
                }
            )
        tool_definitions: list[dict] = []
        tool_handlers: dict[str, Callable[[dict], str]] = {}
        search_runs: list[dict[str, str]] = []
        canvas_updated_by_reply: str | None = None

        tool_definitions.append(
            {
                "type": "function",
                "function": {
                    "name": "current_datetime",
                    "description": "Return the current date and time in ISO 8601 format (system timezone).",
                    "parameters": {
                        "type": "object",
                        "properties": {},
                        "additionalProperties": False,
                    },
                },
            }
        )

        def current_datetime(_: dict) -> str:
            return current_datetime_string()

        tool_handlers["current_datetime"] = current_datetime

        if embedder and db.project_has_documents(project_id):
            tool_definitions.append(
                {
                    "type": "function",
                    "function": {
                        "name": "search_documentstore",
                        "description": "Search the project document store for background knowledge and include the results in your reply.",
                        "parameters": {
                            "type": "object",
                            "properties": {
                                "query": {
                                    "type": "string",
                                    "description": "Natural language description of what information to retrieve from the project documents.",
                                },
                                "top_k": {
                                    "type": "integer",
                                    "description": "Number of matches to retrieve (default 5). Use a lower number if you only need a few references.",
                                    "minimum": 1,
                                    "maximum": 10,
                                },
                            },
                            "required": ["query"],
                            "additionalProperties": False,
                        },
                    },
                }
            )

            def search_documents(arguments: dict) -> str:
                query = (arguments.get("query") or "").strip()
                top_k = int(arguments.get("top_k", 5) or 5)
                top_k = max(1, min(10, top_k))
                if not query:
                    return json.dumps({"error": "Query is required"})
                embedding_vector = embedder.embed(query)
                matches = db.search_document_chunks(project_id, embedding_vector, top_k)
                formatted: list[dict] = []
                if matches:
                    formatted = [
                        {
                            "document_id": item["document_id"],
                            "document_name": item["document_name"],
                            "heading": item["heading"],
                            "score": round(item["score"], 6),
                            "summary": item["summary"],
                            "snippet": item["snippet"],
                            "updated_at": item["updated_at"],
                        }
                        for item in matches
                    ]
                else:
                    legacy_matches = db.search_documents(project_id, embedding_vector, top_k)
                    formatted = [
                        {
                            "document_id": item["document_id"],
                            "document_name": item["name"],
                            "heading": "Document",
                            "score": round(item["score"], 6),
                            "summary": item["summary"] or "",
                            "snippet": item["snippet"],
                            "updated_at": item["updated_at"],
                        }
                        for item in legacy_matches
                    ]
                return json.dumps({"results": formatted})

            tool_handlers["search_documentstore"] = search_documents

        if request_payload.canvas_enabled is not False and request_payload.canvas_ai_edit_enabled:
            tool_definitions.append(
                {
                    "type": "function",
                    "function": {
                        "name": "update_canvas",
                        "description": (
                            "Update the shared markdown canvas for this conversation. "
                            "Use when the user asks for edits or you need to restructure the document."
                        ),
                        "parameters": {
                            "type": "object",
                            "properties": {
                                "markdown": {
                                    "type": "string",
                                    "description": "Full updated markdown content for the canvas.",
                                },
                                "summary": {
                                    "type": "string",
                                    "description": "Short summary of what changed.",
                                },
                            },
                            "required": ["markdown"],
                            "additionalProperties": False,
                        },
                    },
                }
            )

            def update_canvas(arguments: dict) -> str:
                nonlocal canvas_updated_by_reply
                markdown = (arguments.get("markdown") or "").strip("\n")
                summary = (arguments.get("summary") or "").strip()
                db.update_canvas(conversation_id, markdown, updated_by="assistant")
                canvas_updated_by_reply = "assistant"
                payload = {"status": "ok"}
                if summary:
                    payload["summary"] = summary
                return json.dumps(payload)

            tool_handlers["update_canvas"] = update_canvas

        conversation_has_search_agent = bool(history.get("search_agent_enabled"))
        if conversation_has_search_agent and search_agent:
            tool_definitions.append(
                {
                    "type": "function",
                    "function": {
                        "name": "ask_search_agent",
                        "description": "Use when you need current information from the web. Send a detailed task to the search agent and return its answer.",
                        "parameters": {
                            "type": "object",
                            "properties": {
                                "search_task": {
                                    "type": "string",
                                    "description": "Detailed task/instructions for the search subagent. Include the topic or question, the exact facts or data points to extract, any constraints (time range, region, depth), and preferred source types (official docs, academic papers, news, etc.). This is not a short search query; provide clear, actionable instructions.",
                                }
                            },
                            "required": ["search_task"],
                            "additionalProperties": False,
                        },
                    },
                }
            )

            def run_search(arguments: dict) -> str:
                search_task = (arguments.get("search_task") or "").strip()
                if not search_task:
                    return json.dumps({"error": "search_task is required"})
                try:
                    response_text = search_agent(search_task).strip()
                except Exception as exc:  # pragma: no cover - defensive logging
                    logger.exception("Search agent failed")
                    response_text = f"Search agent error: {exc}"
                search_runs.append({"search_task": search_task, "answer": response_text})
                return response_text

            tool_handlers["ask_search_agent"] = run_search

        tool_executor_callable = None
        tools_payload: list[dict] | None = tool_definitions or None
        if tool_handlers:
            def tool_executor(name: str, arguments: dict) -> str:
                handler = tool_handlers.get(name)
                if not handler:
                    return json.dumps({"error": f"Unknown tool {name}"})
                return handler(arguments)

            tool_executor_callable = tool_executor

        tool_instruction_chunks: list[str] = []
        if "current_datetime" in tool_handlers:
            tool_instruction_chunks.append(
                "current_datetime(): fetch the current date and time in ISO 8601 format (system timezone)."
            )
        if "search_documentstore" in tool_handlers:
            tool_instruction_chunks.append(
                "search_documentstore(query, top_k?): retrieve supporting evidence from the project's uploaded documents before answering questions that refer to them."
            )
        if "ask_search_agent" in tool_handlers:
            tool_instruction_chunks.append(
                "ask_search_agent(search_task): run a live web search. The search_task should be a clear instruction for the subagent, specifying the topic, required data points, constraints, and preferred source types."
            )
        if "update_canvas" in tool_handlers:
            tool_instruction_chunks.append(
                "update_canvas(markdown, summary?): update the shared markdown canvas if the user asks you to edit or restructure it."
            )
        if tool_instruction_chunks:
            system_messages.append(
                {
                    "role": "system",
                    "content": (
                        "You have access to additional tools via function calls. "
                        "Call the relevant tool(s) before responding whenever they could improve accuracy:\n- "
                        + "\n- ".join(tool_instruction_chunks)
                        + "\nAlways prefer tool results over speculation."
                    ),
                    "created_at": project["updated_at"],
                }
            )

        canvas_markdown = conversation.get("canvas_markdown", "") if conversation else ""
        if request_payload.canvas_enabled is not False and request_payload.canvas_ai_edit_enabled:
            system_messages.append(
                {
                    "role": "system",
                    "content": (
                        "If you update the canvas, call update_canvas with the full markdown. "
                        "Afterwards, summarize the changes briefly (1-3 bullets) and do not restate the canvas."
                    ),
                    "created_at": project["updated_at"],
                }
            )
        if request_payload.canvas_enabled is not False and canvas_markdown:
            system_messages.append(
                {
                    "role": "system",
                    "content": (
                        "Canvas (markdown). You can reference this document and update it via update_canvas if allowed. "
                        "Do not repeat the canvas content unless the user asks for it:\n\n"
                        + canvas_markdown
                    ),
                    "created_at": conversation.get("updated_at", project["updated_at"]),
                }
            )

        # Ensure the model always sees a current_datetime tool call and its result
        # at the start of the prompt. If the conversation history already contains
        # a tool message named 'current_datetime', don't inject again. This is an
        # in-memory injection only (we do not persist here) so the LLM can use the
        # timestamp immediately on the first call.
        has_datetime_tool = any(
            (m.get("role") == "tool" and m.get("name") == "current_datetime")
            for m in serialized_messages
        )

        if not has_datetime_tool:
            tool_call_id = f"call_{uuid.uuid4().hex}"
            assistant_tool_entry = {
                "role": "assistant",
                "content": "",
                "tool_calls": [
                    {
                        "id": tool_call_id,
                        "type": "function",
                        "function": {"name": "current_datetime", "arguments": "{}"},
                    }
                ],
            }
            tool_entry = {
                "role": "tool",
                "content": current_datetime_string(),
                "tool_call_id": tool_call_id,
                "name": "current_datetime",
            }
            prompt_messages = [*system_messages, assistant_tool_entry, tool_entry, *serialized_messages]
        else:
            prompt_messages = [*system_messages, *serialized_messages]

        reply = model.generate_reply(
            prompt_messages,
            tools=tools_payload,
            tool_executor=tool_executor_callable,
        )
        metadata: dict[str, list[dict[str, str]]] = {}
        if search_runs:
            metadata["search_tool_runs"] = search_runs
        db.append_message(
            conversation_id,
            "assistant",
            reply,
            parent_id=user_message_id,
            metadata=metadata or None,
        )
        updated = db.get_conversation(conversation_id)
        if updated is None:
            raise HTTPException(status_code=404, detail="Conversation not found")
        detail = serialize_detail(updated)
        return ChatResponse(
            conversation_id=conversation_id,
            title=detail.title,
            updated_at=detail.updated_at,
            project_id=detail.project_id,
            reply=reply,
            messages=detail.messages,
            search_agent_enabled=detail.search_agent_enabled,
            canvas_markdown=detail.canvas_markdown,
            canvas_updated_by=canvas_updated_by_reply,
        )

    @app.post(
        "/api/transcribe",
        dependencies=[Depends(require_auth)],
    )
    async def transcribe_endpoint(
        file: UploadFile = File(...),
        conversation_id: str | None = Form(None),
        prompt_context: str | None = Form(None),
        db: Database = Depends(get_db),
        transcriber: Callable[[bytes, str, str, str], str] = Depends(get_transcriber),
    ) -> dict:
        prompt_parts: list[str] = []
        if conversation_id:
            conversation = db.get_conversation(conversation_id)
            if conversation:
                combined = "\n".join(f"{msg.role}: {msg.content}" for msg in conversation["messages"])
                conversation_tail = combined[-500:]
                project = db.get_project(conversation["project_id"])
                if project and project.get("system_prompt"):
                    prompt_parts.append(project["system_prompt"].strip())
                if conversation_tail:
                    prompt_parts.append(conversation_tail)
        if prompt_context:
            prompt_parts.append(prompt_context[-500:])
        prompt_source = "\n".join(part for part in prompt_parts if part)
        payload = await file.read()
        if not payload:
            raise HTTPException(status_code=400, detail="Audio file is empty")
        try:
            transcript = transcriber(
                payload,
                file.filename or "audio.webm",
                file.content_type or "audio/webm",
                prompt_source,
            )
        except RuntimeError as exc:
            raise HTTPException(status_code=400, detail=str(exc))
        return {"transcript": transcript}

    @app.post(
        "/api/tts",
        dependencies=[Depends(require_auth)],
    )
    def tts_endpoint(
        payload: TextToSpeechRequest,
        tts: Callable[[str], tuple[bytes, str]] = Depends(get_tts_generator),
    ) -> Response:
        try:
            audio_bytes, mime_type = tts(payload.text)
        except RuntimeError as exc:
            raise HTTPException(status_code=400, detail=str(exc))
        return Response(content=audio_bytes, media_type=mime_type)

    @app.post(
        "/api/conversations/{conversation_id}/compact",
        response_model=ConversationDetail,
        dependencies=[Depends(require_auth)],
    )
    def compact_history(
        conversation_id: str,
        db: Database = Depends(get_db),
        model: ChatModel = Depends(get_chat_model),
    ) -> ConversationDetail:
        conversation = db.get_conversation(conversation_id)
        if not conversation:
            raise HTTPException(status_code=404, detail="Conversation not found")
        serialized = [msg.to_dict(include_branch=False) for msg in conversation["messages"]]
        summary_text = summarize_messages(serialized, model)
        db.replace_with_compact_message(conversation_id, summary_text)
        updated = db.get_conversation(conversation_id)
        if not updated:
            raise HTTPException(status_code=404, detail="Conversation not found")
        return serialize_detail(updated)

    return app


app = create_app()


def main() -> None:
    import uvicorn

    cfg = load_config()
    host = os.getenv("HOST", cfg.server.host)
    port = int(os.getenv("PORT", cfg.server.port))
    uvicorn.run(
        "server.app:app",
        host=host,
        port=port,
        reload=False,
    )


if __name__ == "__main__":
    main()
