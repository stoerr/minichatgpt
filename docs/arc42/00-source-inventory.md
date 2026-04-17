# Source Document Inventory

**Generated:** 2026-04-17
**Purpose:** Comprehensive inventory of all source documents with arc42 section mapping
and cross-reference analysis. Source scope: `docs//*.md`, `README.md`.

---

## Summary Statistics

| Category | Count |
|----------|-------|
| Project root (README, CLAUDE) | 2 |
| Developer rules (`.claude/rules/`) | 5 |
| Architecture / data model (`docs/`) | 5 |
| Feature specifications (`docs/features/`) | 3 |
| Planned features (`docs/planned/`) | 2 |
| **Total** | **17 documents** |

---

## Document Catalog

### Project Root

| # | File | Status | Date | Key Topics | Arc42 Sections | Cross-References |
|---|------|--------|------|------------|----------------|------------------|
| 1 | `README.md` | Current | — | Tech stack, features overview, installation, environment variables | §01, §02, §03, §04, §07 | docs/APIs.md, docs/DataModel.md |
| 2 | `CLAUDE.md` | Current | — | Code quality rules, git discipline, session protocol | §02, §08 | .claude/rules/git-safety.md, .claude/rules/security.md |

### Developer Rules (`.claude/rules/`)

| # | File | Status | Date | Key Topics | Arc42 Sections | Cross-References |
|---|------|--------|------|------------|----------------|------------------|
| 3 | `.claude/rules/git-safety.md` | Active | — | Commit protocol, amend rules, branch workflow, commit message format | §02, §08 | CLAUDE.md |
| 4 | `.claude/rules/security.md` | Active | — | Sensitive file access prohibition, exec.Command safety, path traversal prevention, credential storage, output sanitisation | §02, §08, §10 | CLAUDE.md |
| 5 | `.claude/rules/java-conventions.md` | Active | — | Java error handling (log errors with stacktrace), unit test execution (`mvn test`) | §02, §08, §10 | docs/planned/Unittests.md |
| 6 | `.claude/rules/go-conventions.md` | Active (streb) | — | Go naming, error wrapping, package structure, testify, Cobra/Viper/Bubble Tea | §02, §05 | .claude/rules/streb-architecture.md |
| 7 | `.claude/rules/streb-architecture.md` | Active (streb) | — | Provider/Installer interfaces, CLI command structure, Viper config locations, performance targets (<100 ms startup), error messages | §02, §04, §05, §10 | .claude/rules/go-conventions.md |

### Architecture & Data Model (`docs/`)

| # | File | Status | Date | Key Topics | Arc42 Sections | Cross-References |
|---|------|--------|------|------------|----------------|------------------|
| 8 | `docs/Actions.md` | Current | — | All model tools: `current_datetime`, `search_documentstore`, `update_canvas`, `ask_search_agent`; system prompt fragments; conditional registration logic | §05, §06, §08 | docs/APIs.md, docs/planned/Memory.md |
| 9 | `docs/Allfeatures.md` | Current | — | User-facing feature catalogue: projects, chats, documents, voice, UI/UX | §01, §03, §06 | README.md |
| 10 | `docs/APIs.md` | Current | — | Full REST API reference: conversations, chat, projects, documents, KB sync, speech; auth header scheme | §03, §05, §06 | docs/DataModel.md, docs/features/Sync.md |
| 11 | `docs/DataModel.md` | Current | — | JPA entity model: `projects`, `conversations`, `messages` (tree with branching), `documents`, `document_chunks`, `kb_files`; FK strategy | §05, §08 | docs/APIs.md, docs/features/Sync.md |
| 12 | `docs/ExtensionIdeas.md` | Informal backlog | — | Auto-title, RAG on chats, canvas modification actions, JSON storage alternative, private knowledge projects | §11 | — |

### Feature Specifications (`docs/features/`)

| # | File | Status | Date | Key Topics | Arc42 Sections | Cross-References |
|---|------|--------|------|------------|----------------|------------------|
| 13 | `docs/features/Canvas.md` | Current | — | Per-conversation Markdown canvas; user & AI edits; undo last AI action; dictation; conflict prevention; data persistence | §01, §05, §06, §08 | docs/Actions.md, docs/APIs.md |
| 14 | `docs/features/Sync.md` | Current | — | KB sync REST API; client config (`.minichatgpt.sync`); md5-based diffing; Node.js sync tool; path safety rules; error codes | §03, §05, §06, §08 | docs/APIs.md, docs/DataModel.md |
| 15 | `docs/features/Talkmode.md` | Current | — | Talk Mode VAD (browser SpeechRecognition); capture & transcription flow; TTS interruption; speaker mode toggle; error recovery | §01, §06, §08, §10, §11 | docs/APIs.md |

### Planned Features (`docs/planned/`)

| # | File | Status | Date | Key Topics | Arc42 Sections | Cross-References |
|---|------|--------|------|------------|----------------|------------------|
| 16 | `docs/planned/Memory.md` | Detailed spec, not yet implemented | — | Per-conversation memory scope (none/project/global); automatic read; explicit tools; temporary memory injection; prompt order | §01, §05, §06, §08 | docs/Actions.md |
| 17 | `docs/planned/Unittests.md` | Recommendations | — | Unit test strategy for 7 high-value services; testing style (no live OpenAI, mocks only for collaboration); complement to ApiIntegrationTest | §10, §11 | All service files |

---

## Arc42 Coverage Map

| Arc42 Section | Source Documents | Coverage |
|--------------|-----------------|----------|
| §01 Introduction and Goals | README.md, docs/Allfeatures.md, docs/features/Canvas.md, docs/features/Talkmode.md, docs/planned/Memory.md | **Rich** |
| §02 Constraints | CLAUDE.md, .claude/rules/git-safety.md, .claude/rules/security.md, .claude/rules/java-conventions.md, .claude/rules/go-conventions.md, .claude/rules/streb-architecture.md, README.md | **Rich** |
| §03 Context and Scope | README.md, docs/APIs.md, docs/Allfeatures.md, docs/features/Sync.md | **Adequate** |
| §04 Solution Strategy | README.md, .claude/rules/streb-architecture.md | **Sparse** — technology choices stated but rationale undocumented |
| §05 Building Block View | docs/DataModel.md, docs/Actions.md, docs/APIs.md, docs/features/Canvas.md, docs/features/Sync.md, docs/planned/Memory.md | **Rich** |
| §06 Runtime View | docs/Actions.md, docs/APIs.md, docs/features/Canvas.md, docs/features/Sync.md, docs/features/Talkmode.md, docs/planned/Memory.md | **Rich** |
| §07 Deployment View | README.md | **Sparse** — start command, data directory, env vars only; no CI/CD, Docker, or scaling info |
| §08 Crosscutting Concepts | .claude/rules/security.md, .claude/rules/java-conventions.md, docs/Actions.md, docs/DataModel.md, docs/features/Sync.md, docs/features/Talkmode.md, docs/planned/Memory.md | **Rich** |
| §09 Architecture Decisions | _(none)_ | **None** — no ADRs found |
| §10 Quality Requirements | .claude/rules/security.md, .claude/rules/streb-architecture.md, .claude/rules/java-conventions.md, docs/planned/Unittests.md, docs/features/Talkmode.md | **Adequate** |
| §11 Risks and Technical Debt | docs/ExtensionIdeas.md, docs/planned/Unittests.md, docs/features/Talkmode.md | **Sparse** — implicit risks, no formal risk register |
| §12 Glossary | _(none)_ | **None** — no dedicated glossary |

---

## Contradictions

### Developer rules target two different projects/languages

- **Source A:** `.claude/rules/go-conventions.md` — mandates Go naming (`mixedCaps`), Cobra/Viper/Bubble Tea, Go build tags, testify, package layout `internal/{cli,config,installer,platform,tools}`
- **Source B:** `.claude/rules/streb-architecture.md` — mandates Go-based `Provider`/`Installer` interfaces, Cobra CLI command structure, `.streb/config.yaml` config paths, performance targets for a CLI tool
- **Observed fact:** `minichatgpt` is a Java Spring Boot application; these rules appear to belong to a separate project (`streb`) that shares this repository's `.claude/` rules folder
- **Severity:** Minor — these rules are not wrong; they simply do not apply to the Java codebase. Risk: an agent could mistakenly apply Go conventions to Java code.
- **Recommended resolution:** Move streb rules to a separate `.claude/rules/streb/` subfolder and add a note in each rule file clearly scoping it to Go/streb code only.

---

## Gaps

### §04 Solution Strategy — technology rationale undocumented
No document explains *why* the following decisions were made:
- H2 over PostgreSQL or other relational databases (README mentions migrated from SQLite)
- Spring AI abstraction over direct OpenAI client
- Vanilla JS + Bootstrap over a modern framework (React, Vue)
- Flyway for migration management

**Recommended source:** An ADR or a brief §04 section in the arc42 doc itself.

### §07 Deployment View — no infrastructure documentation
README describes the start command and data directory but omits:
- Docker / containerisation approach (if any)
- CI/CD pipeline setup
- Environment configuration for staging vs. production
- Reverse proxy / TLS termination
- Backup strategy for H2 database file

**Recommended source:** A `docs/deployment.md` or a §07 section.

### §09 Architecture Decisions — no ADRs
No Architecture Decision Records exist. Key decisions that warrant ADRs:
- Choice of H2 vs. other databases
- Message-tree data model for conversation branching
- In-process tool execution (Spring AI `@Tool`) vs. external agent
- md5-based sync diffing
- Canvas undo held in frontend only (not persisted)

**Recommended source:** Create `docs/adr/` directory with ADRs using MADR or similar format.

### §12 Glossary — no dedicated glossary
Domain terms used across documents without definition:
- **Compact** — conversation history compaction operation
- **Canvas** — per-conversation Markdown workspace
- **KB (Knowledge Base)** — project-scoped synced files
- **Talk Mode** — hands-free VAD-driven dialog
- **Voice Mode** — push-to-talk overlay (distinct from Talk Mode)
- **Search Agent** — external web search sub-agent
- **Memory scope** — project vs. global vs. none (planned feature)
- **Branch** — alternative user message / response fork in conversation tree

**Recommended source:** `docs/arc42/12-glossary.md` or a §12 section.

---

## Supersession Chain

| Superseded Document | Superseded By | Date | Reason |
|--------------------|---------------|------|--------|
| _(none found)_ | — | — | No document explicitly supersedes another |

---

## Open Questions (from source documents)

| # | Question | Source | Arc42 Section |
|---|----------|--------|---------------|
| 1 | Should Canvas auto-sync with last AI response or only on explicit action? | docs/features/Canvas.md | §06 |
| 2 | Should `conversation`-scoped memory be added in a later version? | docs/planned/Memory.md | §01, §05 |
| 3 | What is the precise Talk Mode fallback when `speechend` never fires? | docs/features/Talkmode.md | §06, §08 |
| 4 | What external service backs `ask_search_agent`? How is it configured? | docs/Actions.md | §03, §05 |
| 5 | What is the compact algorithm? How is history summarised? | docs/APIs.md | §06, §05 |
| 6 | How are canvas edit conflicts resolved when user and AI edit simultaneously? | docs/features/Canvas.md | §06, §08 |
| 7 | Which TTS provider is used and how is audio format configured? | README.md | §03 |
| 8 | How does `prompt_context` in `/api/transcribe` improve transcription accuracy? | docs/APIs.md | §06 |
