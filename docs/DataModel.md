# MiniChatGPT Data Model

This document describes the current persisted data model as implemented by the JPA entities in `src/main/java/net/stoerr/minichatgpt/model/` and the baseline schema in `src/main/resources/db/migration/V1__baseline.sql`.

## Entity Relationship Diagram

```mermaid
erDiagram
    projects ||--o{ conversations : owns
    projects ||--o{ documents : owns
    projects ||--o{ document_chunks : owns
    projects ||--o{ kb_files : owns
    conversations ||--o{ messages : contains
    documents ||--o{ document_chunks : split_into
    kb_files o|--|| documents : ingested_as

    projects {
        string id PK
        string name
        string description
        string notes
        string system_prompt
        timestamp created_at
        timestamp updated_at
    }

    conversations {
        string id PK
        string project_id FK
        string title
        boolean search_agent_enabled
        string canvas_markdown
        timestamp canvas_updated_at
        string canvas_updated_by
        bigint root_message_id
        string provider
        timestamp created_at
        timestamp updated_at
    }

    CANVAS_VERSIONS {
        bigint id PK
        string conversation_id FK
        int version
        string canvas_markdown
        string updated_by
        timestamp created_at
        string label "nullable, max 200, user-given"
    }

    messages {
        bigint id PK
        string conversation_id FK
        bigint parent_id
        bigint active_child_id
        string role
        string content
        string metadata
        string reasoning_items
        string tool_calls
        string tool_call_id
        string tool_name
        timestamp created_at
    }

    documents {
        string id PK
        string project_id FK
        string kb_file_id
        string name
        string original_filename
        string mime_type
        bigint size
        string content
        string summary
        string embedding
        double embedding_norm
        timestamp created_at
        timestamp updated_at
    }

    document_chunks {
        string id PK
        string document_id FK
        string project_id FK
        int chunk_index
        string heading
        string content
        string summary
        string embedding
        double embedding_norm
        timestamp created_at
        timestamp updated_at
    }

    kb_files {
        string id PK
        string project_id FK
        string path
        string md5
        bigint size
        bytes content
        timestamp created_at
        timestamp updated_at
    }

    advisors {
        string project_id PK FK -> projects(id)
        string id PK
        string icon
        string name
        string system_prompt
        boolean enabled
    }
```

## Notes

- `messages.parent_id` and `messages.active_child_id` are logical self-references used for branching and branch selection. They are stored as IDs but are not declared as foreign-key constraints in the current schema.
- `conversations.root_message_id` points to the root of the currently active message path. It is also stored without a declared foreign-key constraint.
- `conversations.provider` holds an optional per-conversation chat provider override (`"openai"`/`"anthropic"`); `NULL`/blank means the global/server default applies.
- `documents.kb_file_id` links an ingested searchable document to its underlying synced knowledge-base file when that document originates from the sync/file layer.
- `document_chunks` reference both `documents` and `projects` so chunk retrieval and project-scoped search can be performed efficiently.
