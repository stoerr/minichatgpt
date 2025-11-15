from __future__ import annotations

from pydantic import BaseModel, Field
from typing import List, Optional


class MessagePayload(BaseModel):
    role: str
    content: str
    created_at: str


class ConversationSummary(BaseModel):
    id: str
    title: str
    created_at: str
    updated_at: str


class ConversationDetail(ConversationSummary):
    messages: List[MessagePayload]


class ChatRequest(BaseModel):
    conversation_id: Optional[str] = Field(None, description="Existing conversation identifier")
    message: str = Field(..., min_length=1)


class ChatResponse(BaseModel):
    conversation_id: str
    title: str
    updated_at: str
    reply: str
    messages: List[MessagePayload]


class RenameConversation(BaseModel):
    title: str = Field(..., min_length=1, max_length=100)


class TextToSpeechRequest(BaseModel):
    text: str = Field(..., min_length=1, max_length=4096)
