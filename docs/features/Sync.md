# Sync Feature

Sync keeps local knowledge files aligned with the per-project Knowledge Base in MinichatGPT. A dedicated sync token authorizes the REST API; the regular UI password is not used.

## Configuration
- Client: `.minichatgpt.sync` (formatted JSON) in the project directory:
  ```json
  {
    "url": "https://minichatgpt.example.com",
    "projectId": "demo-project",
    "token": "SYNC_SECRET",
    "include": ["docs/**/*.md", "notes/*.txt"],
    "exclude": ["node_modules/**", ".git/**"]
  }
  ```
- Server: define sync token and file size limit in `minichatgpt.conf` (e.g. section `[sync]`):
  ```
  [sync]
  token = SYNC_SECRET
  max_file_bytes = 10485760  # 10 MB
  ```

## REST API (path-based project ID)
- Base: `/api/projects/{projectId}/files`
>- Auth: header `X-Sync-Token: <token>`
- Hash: `md5` of file content (hash-only diff, no timestamp merges)
- Content transfer: Base64 in JSON

### Endpoints
- `GET /api/projects/{projectId}/files`
  - Returns metadata only for all files: `[{id, path, md5, size, updated_at}]`
- `POST /api/projects/{projectId}/files`
  - Create a new file.
  - Request: `{path, md5, content_base64}`
  - Response `201`: `{id, path, md5, size, updated_at}`
- `PUT /api/projects/{projectId}/files/{fileId}`
  - Update content (and optionally rename via `path`).
  - Request: `{md5, content_base64, path?}`
  - Response `200`: `{id, path, md5, size, updated_at}`
- `GET /api/projects/{projectId}/files/{fileId}`
  - Returns metadata and content: `{id, path, md5, size, content_base64, updated_at}`
  - Optional query `?content=false` may omit content.
- `DELETE /api/projects/{projectId}/files/{fileId}`
  - Deletes the file; Response `204`

### Error codes
- `401` invalid token
- `404` project or file unknown
- `409` path collision (path already owned by another file)
- `413` file too large (limit from `max_file_bytes`)
- `400` invalid body or path traversal (`..`, etc.)

## Data model
- Table `kb_files` (reuse existing `project_id`)
- Columns: `id (PK)`, `project_id`, `path` (per project unique), `md5`, `content`, `updated_at`
- Path rules: relative, normalized, no traversal; regular files only

## Client sync tool (`tools/synctool`)
- Node.js script with shebang, no external dependencies
- Steps:
  1) Load/validate config (`--config` optional), never log the token
  2) Collect files via `include`/`exclude` (regular files only)
  3) Compute `md5`
  4) Fetch remote metadata via `GET /files`
  5) Diff:
     - New/changed → `POST` (new) or `PUT` (known `id`)
     - Missing locally → `DELETE`
  6) Options: `--dry-run` (show diff only), `--verbose`
- Output: summary of upload/update/delete; clear errors without exposing the token
