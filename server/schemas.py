from __future__ import annotations

from pydantic import BaseModel, Field
from typing import Any, Dict, List, Optional


class MessagePayload(BaseModel):
    id: int
    role: str
    content: str
    created_at: str
    metadata: Dict[str, Any] = Field(default_factory=dict)
    tool_calls: Optional[List[Dict[str, Any]]] = None
    tool_call_id: Optional[str] = None
    name: Optional[str] = None
    branch_index: Optional[int] = None
    branch_count: Optional[int] = None
    branch_prev_id: Optional[int] = None
    branch_next_id: Optional[int] = None


class ConversationSummary(BaseModel):
    id: str
    title: str
    project_id: str
    created_at: str
    updated_at: str
    search_agent_enabled: bool


class ConversationDetail(ConversationSummary):
    messages: List[MessagePayload]
    canvas_markdown: str = ""
    canvas_updated_at: Optional[str] = None
    canvas_updated_by: Optional[str] = None


class ChatRequest(BaseModel):
    conversation_id: Optional[str] = Field(None, description="Existing conversation identifier")
    project_id: Optional[str] = Field(
        None, description="Project to attach the conversation to when creating a new one"
    )
    message: str = Field(..., min_length=1)
    edit_from_index: Optional[int] = Field(
        None,
        ge=0,
        description="If set, create a new branch by editing the user message at this index.",
    )
    edit_message_id: Optional[int] = Field(
        None,
        ge=1,
        description="If set, create a new branch by editing the user message with this id.",
    )
    search_agent_enabled: Optional[bool] = Field(
        None,
        description="Optional flag to enable or disable the search agent for this conversation",
    )
    speech_system_prompt: Optional[str] = Field(
        None,
        description="Optional system prompt fragment to apply when speech output is enabled",
        max_length=4000,
    )
    canvas_markdown: Optional[str] = Field(
        None,
        description="Optional canvas markdown to store and include with the chat prompt.",
        max_length=200000,
    )
    canvas_enabled: Optional[bool] = Field(
        None,
        description="Whether the canvas should be included in the chat prompt for this request.",
    )
    canvas_ai_edit_enabled: Optional[bool] = Field(
        None,
        description="Whether the assistant is allowed to update the canvas during this request.",
    )


class ChatResponse(BaseModel):
    conversation_id: str
    title: str
    updated_at: str
    project_id: str
    reply: str
    messages: List[MessagePayload]
    search_agent_enabled: bool
    canvas_markdown: str = ""
    canvas_updated_by: Optional[str] = None


class CanvasUpdateRequest(BaseModel):
    canvas_markdown: str = Field("", max_length=200000)


class CanvasState(BaseModel):
    canvas_markdown: str = ""
    canvas_updated_at: Optional[str] = None
    canvas_updated_by: Optional[str] = None


class RenameConversation(BaseModel):
    title: str = Field(..., min_length=1, max_length=100)


class TextToSpeechRequest(BaseModel):
    text: str = Field(..., min_length=1, max_length=4096)


class ProjectPayload(BaseModel):
    id: str
    name: str
    description: str
    notes: str
    system_prompt: str
    is_default: bool
    created_at: str
    updated_at: str


class ProjectUpsert(BaseModel):
    name: str = Field(..., min_length=1, max_length=120)
    description: str = Field("", max_length=2000)
    notes: str = Field("", max_length=4000)
    system_prompt: str = Field("", max_length=4000)


class MoveConversation(BaseModel):
    project_id: str = Field(..., min_length=1)


class SearchAgentToggle(BaseModel):
    enabled: bool


class SearchAgentStatus(BaseModel):
    search_agent_enabled: bool


class DocumentSummary(BaseModel):
    id: str
    project_id: str
    name: str
    original_filename: str
    mime_type: str
    size: int
    summary: str
    created_at: str
    updated_at: str


class DocumentDetail(DocumentSummary):
    content: str


class DocumentChunk(BaseModel):
    id: str
    document_id: str
    project_id: str
    chunk_index: int
    heading: str
    summary: str
    content: str
    updated_at: str


class SyncFileMeta(BaseModel):
    id: str
    path: str
    md5: str
    size: int
    updated_at: str


class SyncFileDetail(SyncFileMeta):
    content_base64: str


class SyncFileCreate(BaseModel):
    path: str
    md5: str
    content_base64: str


class SyncFileUpdate(BaseModel):
    md5: str | None = None
    content_base64: str | None = None
    path: str | None = Field(default=None)


class InterruptAssistantRequest(BaseModel):
    spoken_text: str = Field("", description="Text already spoken by the assistant during TTS playback")


class MessageBranchSelect(BaseModel):
    message_id: int = Field(..., ge=1)
