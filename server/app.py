from __future__ import annotations

#!/usr/bin/env python3
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Callable, List
import os
import textwrap

from fastapi import Depends, FastAPI, File, Form, HTTPException, Query, Request, UploadFile, status
from fastapi.responses import FileResponse, Response
from fastapi.staticfiles import StaticFiles

from .auth import enforce_token
from .config import AppConfig, load_config
from .database import DEFAULT_PROJECT_ID, Database
from .openai_client import ChatModel, build_chat_model, synthesize_speech, transcribe_audio
from .schemas import (
    ChatRequest,
    ChatResponse,
    ConversationDetail,
    ConversationSummary,
    MoveConversation,
    MessagePayload,
    ProjectPayload,
    ProjectUpsert,
    RenameConversation,
    TextToSpeechRequest,
)


def create_app(config_path: str | Path | None = None) -> FastAPI:
    config = load_config(config_path)
    database = Database(config.server.database_path)
    chat_model = build_chat_model(config)

    def perform_transcription(
        file_bytes: bytes, filename: str, content_type: str, prompt: str
    ) -> str:
        return transcribe_audio(config, file_bytes, filename, content_type, prompt)

    def perform_tts(text: str) -> tuple[bytes, str]:
        return synthesize_speech(config, text)

    static_directory = config.server.static_dir
    static_directory.mkdir(parents=True, exist_ok=True)

    @asynccontextmanager
    async def lifespan(_: FastAPI):
        database.init_schema()
        yield
        database.close()

    app = FastAPI(title="MiniChatGPT", version="0.1.0", lifespan=lifespan)

    app.mount("/static", StaticFiles(directory=static_directory), name="static")

    def get_config() -> AppConfig:
        return config

    def get_db() -> Database:
        return database

    def get_chat_model() -> ChatModel:
        return chat_model

    def get_transcriber() -> Callable[[bytes, str, str, str], str]:
        return perform_transcription

    def get_tts_generator() -> Callable[[str], tuple[bytes, str]]:
        return perform_tts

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

    def serialize_detail(conversation: dict) -> ConversationDetail:
        return ConversationDetail(
            id=conversation["id"],
            title=conversation["title"],
            project_id=conversation["project_id"],
            created_at=conversation["created_at"],
            updated_at=conversation["updated_at"],
            messages=[MessagePayload(**msg.to_dict()) for msg in conversation["messages"]],
        )

    def serialize_project(project: dict) -> ProjectPayload:
        return ProjectPayload(
            id=project["id"],
            name=project["name"],
            description=project["description"],
            system_prompt=project["system_prompt"],
            is_default=project["is_default"],
            created_at=project["created_at"],
            updated_at=project["updated_at"],
        )

    app.state.get_chat_model_dependency = get_chat_model  # type: ignore[attr-defined]
    app.state.get_db_dependency = get_db  # type: ignore[attr-defined]
    app.state.get_transcriber_dependency = get_transcriber  # type: ignore[attr-defined]
    app.state.get_tts_dependency = get_tts_generator  # type: ignore[attr-defined]

    @app.get("/", response_class=FileResponse)
    def home(cfg: AppConfig = Depends(get_config)) -> FileResponse:
        index_path = cfg.server.static_dir / "index.html"
        if not index_path.exists():
            raise HTTPException(status_code=404, detail="index.html is missing from static directory")
        return FileResponse(index_path)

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
        return [ConversationSummary(**item) for item in payload]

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
        project_id = db.create_project(name, payload.description or "", payload.system_prompt or "")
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
        "/api/chat",
        response_model=ChatResponse,
        dependencies=[Depends(require_auth)],
    )
    def chat(
        request_payload: ChatRequest,
        db: Database = Depends(get_db),
        model: ChatModel = Depends(get_chat_model),
    ) -> ChatResponse:
        conversation_id = request_payload.conversation_id
        conversation = None
        project_id = request_payload.project_id or DEFAULT_PROJECT_ID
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
            conversation = db.get_conversation(conversation_id)

        project = db.get_project(project_id)
        if not project:
            raise HTTPException(status_code=404, detail="Project not found")

        db.append_message(conversation_id, "user", request_payload.message)
        history = db.get_conversation(conversation_id)
        if history is None:
            raise HTTPException(status_code=404, detail="Conversation not found")
        serialized_messages = [msg.to_dict() for msg in history["messages"]]
        system_prompt = (project.get("system_prompt") or "").strip()
        prompt_messages = serialized_messages
        if system_prompt:
            prompt_messages = [
                {"role": "system", "content": system_prompt, "created_at": project["updated_at"]},
                *serialized_messages,
            ]
        reply = model.generate_reply(prompt_messages)
        db.append_message(conversation_id, "assistant", reply)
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
        )

    @app.post(
        "/api/transcribe",
        dependencies=[Depends(require_auth)],
    )
    async def transcribe_endpoint(
        file: UploadFile = File(...),
        conversation_id: str | None = Form(None),
        db: Database = Depends(get_db),
        transcriber: Callable[[bytes, str, str, str], str] = Depends(get_transcriber),
    ) -> dict:
        prompt_source = ""
        if conversation_id:
            conversation = db.get_conversation(conversation_id)
            if conversation:
                combined = "\n".join(f"{msg.role}: {msg.content}" for msg in conversation["messages"])
                prompt_source = combined[-1000:]
                project = db.get_project(conversation["project_id"])
                if project and project.get("system_prompt"):
                    prompt_source = (
                        f"{project['system_prompt'].strip()}\n{prompt_source}".strip()
                    )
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
        serialized = [msg.to_dict() for msg in conversation["messages"]]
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
