from __future__ import annotations

from fastapi.testclient import TestClient


def auth_headers() -> dict[str, str]:
    return {"X-APP-TOKEN": "test-token"}


def test_requires_token(client: TestClient) -> None:
    response = client.get("/api/conversations")
    assert response.status_code == 401


def test_chat_flow_creates_conversation(client: TestClient) -> None:
    response = client.post(
        "/api/chat",
        json={"message": "Hello world"},
        headers=auth_headers(),
    )
    assert response.status_code == 200
    payload = response.json()
    assert payload["reply"] == "echo: Hello world"
    conversation_id = payload["conversation_id"]

    detail = client.get(f"/api/conversations/{conversation_id}", headers=auth_headers())
    assert detail.status_code == 200
    detail_payload = detail.json()
    assert len(detail_payload["messages"]) == 2
    assert detail_payload["messages"][0]["role"] == "user"
    assert detail_payload["messages"][1]["role"] == "assistant"

    listing = client.get("/api/conversations", headers=auth_headers())
    assert listing.status_code == 200
    listed = listing.json()
    assert listed[0]["id"] == conversation_id


def test_rename_conversation(client: TestClient) -> None:
    initial = client.post(
        "/api/chat",
        json={"message": "Initial"},
        headers=auth_headers(),
    ).json()
    conversation_id = initial["conversation_id"]

    rename = client.post(
        f"/api/conversations/{conversation_id}/rename",
        json={"title": "Project Updates"},
        headers=auth_headers(),
    )
    assert rename.status_code == 204

    detail = client.get(f"/api/conversations/{conversation_id}", headers=auth_headers())
    assert detail.status_code == 200
    assert detail.json()["title"] == "Project Updates"


def test_delete_conversation(client: TestClient) -> None:
    created = client.post(
        "/api/chat",
        json={"message": "Temp"},
        headers=auth_headers(),
    ).json()
    conversation_id = created["conversation_id"]

    delete_response = client.delete(f"/api/conversations/{conversation_id}", headers=auth_headers())
    assert delete_response.status_code == 204

    missing = client.get(f"/api/conversations/{conversation_id}", headers=auth_headers())
    assert missing.status_code == 404

    listing = client.get("/api/conversations", headers=auth_headers()).json()
    assert all(item["id"] != conversation_id for item in listing)


def test_transcribe_endpoint_uses_prompt(client: TestClient) -> None:
    created = client.post(
        "/api/chat",
        json={"message": "Prompt help"},
        headers=auth_headers(),
    ).json()
    conversation_id = created["conversation_id"]

    response = client.post(
        "/api/transcribe",
        headers=auth_headers(),
        files={"file": ("speech.webm", b"fake-bytes", "audio/webm")},
        data={"conversation_id": conversation_id},
    )
    assert response.status_code == 200
    assert response.json()["transcript"] == "stub transcript"
    captured = getattr(client, "captured_transcriptions", {})
    assert "Prompt help" in captured.get("prompt", "")


def test_compact_conversation(client: TestClient) -> None:
    created = client.post(
        "/api/chat",
        json={"message": "Need summary content"},
        headers=auth_headers(),
    ).json()
    conversation_id = created["conversation_id"]

    compact = client.post(
        f"/api/conversations/{conversation_id}/compact",
        headers=auth_headers(),
    )
    assert compact.status_code == 200
    data = compact.json()
    assert len(data["messages"]) == 2
    assert data["messages"][0]["role"] == "user"
    assert data["messages"][0]["content"] == "What did we talk about?"
    assert data["messages"][1]["role"] == "assistant"
    assert data["messages"][1]["content"].startswith("Let me summarize our previous conversation:")


def test_tts_endpoint_returns_binary_audio(client: TestClient) -> None:
    response = client.post(
        "/api/tts",
        headers=auth_headers(),
        json={"text": "Read this aloud"},
    )
    assert response.status_code == 200
    assert response.headers["content-type"] == "audio/wav"
    assert response.content == b"stub audio"
