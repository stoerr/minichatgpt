from __future__ import annotations

import base64
import json
import time
import hashlib

from datetime import datetime

from fastapi.testclient import TestClient

from server.database import DEFAULT_PROJECT_ID


def auth_headers() -> dict[str, str]:
    return {"X-APP-TOKEN": "test-token"}


def sync_headers() -> dict[str, str]:
    return {"X-Sync-Token": "sync-token"}


def wait_for(predicate, timeout: float = 1.0, interval: float = 0.05):
    deadline = time.time() + timeout
    result = None
    while time.time() < deadline:
        result = predicate()
        if result:
            return result
        time.sleep(interval)
    return predicate()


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
    assert payload["project_id"] == DEFAULT_PROJECT_ID
    assert payload["search_agent_enabled"] is False
    conversation_id = payload["conversation_id"]

    detail = client.get(f"/api/conversations/{conversation_id}", headers=auth_headers())
    assert detail.status_code == 200
    detail_payload = detail.json()
    assert len(detail_payload["messages"]) == 4
    roles = [msg["role"] for msg in detail_payload["messages"]]
    assert roles == ["assistant", "tool", "user", "assistant"]
    assert detail_payload["messages"][0]["tool_calls"]
    assert detail_payload["messages"][1]["tool_call_id"]
    parsed_time = datetime.fromisoformat(detail_payload["messages"][1]["content"])
    assert parsed_time.second == 0 and parsed_time.microsecond == 0
    assert detail_payload["project_id"] == DEFAULT_PROJECT_ID
    assert detail_payload["search_agent_enabled"] is False
    assert all(msg["metadata"] == {} for msg in detail_payload["messages"])

    listing = client.get(
        f"/api/conversations?project_id={DEFAULT_PROJECT_ID}",
        headers=auth_headers(),
    )
    assert listing.status_code == 200
    listed = listing.json()
    assert listed[0]["id"] == conversation_id
    assert listed[0]["project_id"] == DEFAULT_PROJECT_ID
    assert listed[0]["search_agent_enabled"] is False

    other_listing = client.get("/api/conversations?project_id=missing", headers=auth_headers())
    assert other_listing.status_code == 200
    assert other_listing.json() == []


def test_edit_user_message_creates_branch_on_submit(client: TestClient) -> None:
    first = client.post(
        "/api/chat",
        json={"message": "First draft"},
        headers=auth_headers(),
    ).json()
    conversation_id = first["conversation_id"]
    second = client.post(
        "/api/chat",
        json={"conversation_id": conversation_id, "message": "Second thought"},
        headers=auth_headers(),
    )
    assert second.status_code == 200

    before = client.get(f"/api/conversations/{conversation_id}", headers=auth_headers()).json()
    assert len(before["messages"]) == 6

    original_user = before["messages"][2]
    edited = client.post(
        "/api/chat",
        json={
            "conversation_id": conversation_id,
            "message": "First draft updated",
            "edit_message_id": original_user["id"],
        },
        headers=auth_headers(),
    )
    assert edited.status_code == 200
    payload = edited.json()
    assert len(payload["messages"]) == 4
    assert payload["messages"][2]["content"] == "First draft updated"
    assert payload["messages"][3]["content"] == "echo: First draft updated"
    assert payload["messages"][2]["branch_count"] == 2
    user_messages = [
        msg["content"] for msg in client.dummy_model.last_messages if msg["role"] == "user"
    ]
    assert user_messages == ["First draft updated"]

    after = client.get(f"/api/conversations/{conversation_id}", headers=auth_headers()).json()
    assert len(after["messages"]) == 4
    assert after["messages"][2]["content"] == "First draft updated"
    assert after["messages"][3]["content"] == "echo: First draft updated"

    switched = client.post(
        f"/api/conversations/{conversation_id}/select-message",
        json={"message_id": original_user["id"]},
        headers=auth_headers(),
    )
    assert switched.status_code == 200
    switched_payload = switched.json()
    assert len(switched_payload["messages"]) == 6
    assert switched_payload["messages"][2]["content"] == "First draft"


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
    assert data["messages"][0]["metadata"] == {}
    assert data["messages"][1]["metadata"] == {}


def test_tts_endpoint_returns_binary_audio(client: TestClient) -> None:
    response = client.post(
        "/api/tts",
        headers=auth_headers(),
        json={"text": "Read this aloud"},
    )
    assert response.status_code == 200
    assert response.headers["content-type"] == "audio/wav"
    assert response.content == b"stub audio"


def test_search_agent_flag_on_chat_creation(client: TestClient) -> None:
    response = client.post(
        "/api/chat",
        headers=auth_headers(),
        json={"message": "Need headlines", "search_agent_enabled": True},
    )
    assert response.status_code == 200
    payload = response.json()
    assert payload["search_agent_enabled"] is True
    assert client.dummy_model.last_tools
    tool_names = [tool["function"]["name"] for tool in client.dummy_model.last_tools or []]
    assert "ask_search_agent" in tool_names

    detail = client.get(
        f"/api/conversations/{payload['conversation_id']}",
        headers=auth_headers(),
    )
    assert detail.status_code == 200
    assert detail.json()["search_agent_enabled"] is True

    # disable via chat update
    response = client.post(
        "/api/chat",
        headers=auth_headers(),
        json={
            "conversation_id": payload["conversation_id"],
            "message": "turn off search",
            "search_agent_enabled": False,
        },
    )
    assert response.status_code == 200
    assert response.json()["search_agent_enabled"] is False

    detail = client.get(
        f"/api/conversations/{payload['conversation_id']}",
        headers=auth_headers(),
    )
    assert detail.json()["search_agent_enabled"] is False


def test_current_datetime_tool_returns_iso(client: TestClient) -> None:
    response = client.post(
        "/api/chat",
        json={"message": "use_tools: what time is it?"},
        headers=auth_headers(),
    )
    assert response.status_code == 200
    payload = response.json()
    tool_names = [tool["function"]["name"] for tool in client.dummy_model.last_tools or []]
    assert "current_datetime" in tool_names
    iso_value = payload["reply"].split(" | ")[-1]
    datetime.fromisoformat(iso_value)


def test_search_agent_toggle_and_metadata(client: TestClient) -> None:
    created = client.post(
        "/api/chat",
        json={"message": "Kickoff"},
        headers=auth_headers(),
    ).json()
    conversation_id = created["conversation_id"]
    assert created["search_agent_enabled"] is False

    toggle = client.post(
        f"/api/conversations/{conversation_id}/search-agent",
        headers=auth_headers(),
        json={"enabled": True},
    )
    assert toggle.status_code == 200
    assert toggle.json()["search_agent_enabled"] is True

    follow_up = client.post(
        "/api/chat",
        headers=auth_headers(),
        json={"conversation_id": conversation_id, "message": "latest updates"},
    )
    assert follow_up.status_code == 200
    data = follow_up.json()
    assert data["search_agent_enabled"] is True
    assert any(payload.startswith("search-results") for payload in client.dummy_model.tool_payloads)
    system_chunks = [
        msg["content"]
        for msg in client.dummy_model.last_messages
        if msg.get("role") == "system" and isinstance(msg.get("content"), str)
    ]
    assert any("ask_search_agent" in chunk for chunk in system_chunks)

    detail = client.get(f"/api/conversations/{conversation_id}", headers=auth_headers())
    assert detail.status_code == 200
    conversation = detail.json()
    assistant_message = conversation["messages"][-1]
    runs = assistant_message["metadata"].get("search_tool_runs", [])
    assert len(runs) == 1
    assert runs[0]["search_task"] == "latest updates"
    assert runs[0]["answer"].startswith("search-results:latest updates")


def test_project_management_and_move(client: TestClient) -> None:
    # list projects contains default
    listing = client.get("/api/projects", headers=auth_headers())
    assert listing.status_code == 200
    projects = listing.json()
    default = next((item for item in projects if item["is_default"]), None)
    assert default is not None

    # create new project
    create = client.post(
        "/api/projects",
        headers=auth_headers(),
        json={
            "name": "Research",
            "description": "R&D plans",
            "notes": "Initial notes",
            "system_prompt": "Be concise.",
        },
    )
    assert create.status_code == 201
    new_project = create.json()
    assert new_project["name"] == "Research"
    assert new_project["notes"] == "Initial notes"

    # update project
    updated = client.put(
        f"/api/projects/{new_project['id']}",
        headers=auth_headers(),
        json={
            "name": "Research Hub",
            "description": "Updated",
            "notes": "Refined notes",
            "system_prompt": "Use bullets.",
        },
    )
    assert updated.status_code == 200
    assert updated.json()["name"] == "Research Hub"
    assert updated.json()["notes"] == "Refined notes"

    # Create a chat and move it
    convo = client.post(
        "/api/chat",
        headers=auth_headers(),
        json={"message": "Need organization"},
    ).json()
    assert convo["project_id"] == default["id"]

    move_resp = client.post(
        f"/api/conversations/{convo['conversation_id']}/move",
        headers=auth_headers(),
        json={"project_id": new_project["id"]},
    )
    assert move_resp.status_code == 200
    moved = move_resp.json()
    assert moved["project_id"] == new_project["id"]

    filtered = client.get(
        f"/api/conversations?project_id={new_project['id']}",
        headers=auth_headers(),
    )
    assert filtered.status_code == 200
    assert any(item["id"] == convo["conversation_id"] for item in filtered.json())

    cannot_delete_default = client.delete(
        f"/api/projects/{default['id']}",
        headers=auth_headers(),
    )
    assert cannot_delete_default.status_code == 400

    delete_project = client.delete(
        f"/api/projects/{new_project['id']}",
        headers=auth_headers(),
    )
    assert delete_project.status_code == 204

    missing_conversation = client.get(
        f"/api/conversations/{convo['conversation_id']}",
        headers=auth_headers(),
    )
    assert missing_conversation.status_code == 404


def test_project_document_store_and_tool_search(client: TestClient) -> None:
    projects = client.get("/api/projects", headers=auth_headers()).json()
    project_id = projects[0]["id"]

    upload = client.post(
        f"/api/projects/{project_id}/documents",
        headers=auth_headers(),
        files={"file": ("notes.md", b"# Notes\nImportant context", "text/markdown")},
    )
    assert upload.status_code == 201
    document = upload.json()
    assert document["project_id"] == project_id
    # should appear in sync listing
    sync_listing = client.get(
        f"/api/projects/{project_id}/files",
        headers=sync_headers(),
    )
    assert sync_listing.status_code == 200
    paths = [item["path"] for item in sync_listing.json()]
    assert "notes.md" in paths

    def fetch_listing():
        response = client.get(
            f"/api/projects/{project_id}/documents",
            headers=auth_headers(),
        )
        assert response.status_code == 200
        data = response.json()
        if data and data[0]["summary"].startswith("LLM:"):
            return data
        return None

    docs = wait_for(fetch_listing)
    assert docs and docs[0]["summary"].startswith("LLM:")

    detail_resp = client.get(
        f"/api/projects/{project_id}/documents/{document['id']}",
        headers=auth_headers(),
    )
    assert detail_resp.status_code == 200
    detail_payload = detail_resp.json()
    assert "Important context" in detail_payload["content"]
    assert detail_payload["summary"]

    def fetch_chunks():
        response = client.get(
            f"/api/projects/{project_id}/documents/{document['id']}/chunks",
            headers=auth_headers(),
        )
        assert response.status_code == 200
        data = response.json()
        if data and data[0]["summary"].startswith("LLM:"):
            return data
        return None

    chunks_payload = wait_for(fetch_chunks)
    assert chunks_payload
    assert chunks_payload[0]["content"]

    response = client.post(
        "/api/chat",
        headers=auth_headers(),
        json={"message": "document context"},
    )
    assert response.status_code == 200
    payload = response.json()
    doc_results = json.loads(payload["reply"])
    assert isinstance(doc_results.get("results"), list)
    assert doc_results["results"]

    delete_resp = client.delete(
        f"/api/projects/{project_id}/documents/{document['id']}",
        headers=auth_headers(),
    )
    assert delete_resp.status_code == 204

    missing_doc = client.get(
        f"/api/projects/{project_id}/documents/{document['id']}",
        headers=auth_headers(),
    )
    assert missing_doc.status_code == 404
    sync_after_delete = client.get(
        f"/api/projects/{project_id}/files",
        headers=sync_headers(),
    ).json()
    assert "notes.md" not in [item["path"] for item in sync_after_delete]


def test_sync_requires_token(client: TestClient) -> None:
    projects = client.get("/api/projects", headers=auth_headers()).json()
    project_id = projects[0]["id"]

    response = client.get(f"/api/projects/{project_id}/files")
    assert response.status_code == 401
    assert "X-Sync-Token" in response.json()["detail"]


def test_sync_crud_flow(client: TestClient) -> None:
    projects = client.get("/api/projects", headers=auth_headers()).json()
    project_id = projects[0]["id"]

    empty = client.get(f"/api/projects/{project_id}/files", headers=sync_headers())
    assert empty.status_code == 200
    assert empty.json() == []

    content = b"hello sync"
    digest = hashlib.md5(content).hexdigest()
    create = client.post(
        f"/api/projects/{project_id}/files",
        headers=sync_headers(),
        json={
            "path": "docs/hello.txt",
            "md5": digest,
            "content_base64": base64.b64encode(content).decode("utf-8"),
        },
    )
    assert create.status_code == 201
    created = create.json()
    assert created["path"] == "docs/hello.txt"
    assert created["md5"] == digest
    assert created["size"] == len(content)
    file_id = created["id"]

    listing = client.get(f"/api/projects/{project_id}/files", headers=sync_headers()).json()
    assert len(listing) == 1
    assert listing[0]["id"] == file_id

    detail_no_content = client.get(
        f"/api/projects/{project_id}/files/{file_id}?content=false",
        headers=sync_headers(),
    )
    assert detail_no_content.status_code == 200
    assert detail_no_content.json()["content_base64"] == ""

    detail = client.get(
        f"/api/projects/{project_id}/files/{file_id}",
        headers=sync_headers(),
    )
    assert detail.status_code == 200
    assert base64.b64decode(detail.json()["content_base64"]) == content

    # rename-only, no reupload
    update = client.put(
        f"/api/projects/{project_id}/files/{file_id}",
        headers=sync_headers(),
        json={"path": "docs/hello-renamed.txt"},
    )
    assert update.status_code == 200
    payload = update.json()
    assert payload["path"] == "docs/hello-renamed.txt"
    assert payload["md5"] == digest
    assert payload["size"] == len(content)

    docs_list = client.get(
        f"/api/projects/{project_id}/documents",
        headers=auth_headers(),
    ).json()
    assert any(doc["name"] == "docs/hello-renamed.txt" for doc in docs_list)

    delete_resp = client.delete(
        f"/api/projects/{project_id}/files/{file_id}",
        headers=sync_headers(),
    )
    assert delete_resp.status_code == 204

    after_delete = client.get(f"/api/projects/{project_id}/files", headers=sync_headers()).json()
    assert after_delete == []


def test_sync_size_limit_and_md5_validation(client: TestClient) -> None:
    projects = client.get("/api/projects", headers=auth_headers()).json()
    project_id = projects[0]["id"]

    too_large = b"x" * (1_048_576 + 1)
    large_resp = client.post(
        f"/api/projects/{project_id}/files",
        headers=sync_headers(),
        json={
            "path": "big.bin",
            "md5": hashlib.md5(too_large).hexdigest(),
            "content_base64": base64.b64encode(too_large).decode("utf-8"),
        },
    )
    assert large_resp.status_code == 413

    content = b"hash-mismatch"
    bad_hash_resp = client.post(
        f"/api/projects/{project_id}/files",
        headers=sync_headers(),
        json={
            "path": "bad.md",
            "md5": "deadbeef",
            "content_base64": base64.b64encode(content).decode("utf-8"),
        },
    )
    assert bad_hash_resp.status_code == 400
