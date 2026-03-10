# Spring AI Port Plan

## Goal

Port the Python backend in `server/` to a Spring Boot + Spring AI application in Maven layout under `src/main/java`, using packages rooted at `net.stoerr.minichatgpt.*`.

Target stack for the port:

- Spring Boot
- Spring AI
- Spring Data JPA
- Flyway
- H2 as the embedded application database

This document is the first step: it inventories the Python classes and modules, and proposes the Java classes needed for a clean Spring AI port. It intentionally contains no code examples.

## Recommended Porting Order

1. Create the Spring Boot skeleton, configuration properties, JPA wiring, and Flyway setup.
2. Port persistence and schema management for projects, conversations, messages, documents, chunks, and synced files using JPA entities, repositories, and Flyway migrations.
3. Port API DTOs and REST controllers so the HTTP contract remains stable.
4. Port the chat orchestration service, including message branching, canvas support, and compact-history behavior.
5. Port AI integrations to Spring AI: chat model, embeddings, document summarization, speech transcription, text-to-speech, and web-search agent.
6. Port document ingestion and chunking.
7. Port authentication, static file serving, and request/model logging.
8. Add integration tests mirroring the current Python API behavior.

## Python Backend Inventory

### `server.app`

`create_app`
Builds the FastAPI application, wires configuration, database, model clients, middleware, dependency providers, helper functions, and all HTTP endpoints.

`main`
Starts the HTTP server using the loaded configuration.

This module currently owns too many responsibilities. In the Spring port it should be split across controllers, services, configuration classes, filters, mappers, and utility components.

### `server.auth`

`UNAUTHORIZED`
Prebuilt unauthorized response for the main application token.

`SYNC_UNAUTHORIZED`
Prebuilt unauthorized response for the sync API token.

`enforce_token`
Validates the `X-APP-TOKEN` header using constant-time comparison.

`enforce_sync_token`
Validates the `X-Sync-Token` header using constant-time comparison.

### `server.config`

`ServerSection`
Configuration values for host, port, static directory, and database path.

`AuthSection`
Configuration values for the application access token.

`SyncSection`
Configuration values for file sync token and maximum file size.

`OpenAISection`
Configuration values for OpenAI API access, chat model, TTS, and summarizer settings.

`AppConfig`
Top-level immutable application configuration object.

`ConfigError`
Raised when configuration is missing or malformed.

`load_config`
Loads the INI-style configuration file and produces `AppConfig`.

### `server.database`

`Message`
Conversation message record with branch navigation metadata and serialization support.

`Database`
SQLite-backed persistence layer for projects, conversations, messages, canvas state, documents, document chunks, and knowledge-base files. It also handles schema initialization and migration-like column/table backfills. In the Spring port this responsibility will be replaced by JPA entities, Spring Data repositories, and Flyway migrations.

### `server.document_processing`

`chunk_document`
Splits text or markdown documents into hierarchical chunks with headings and short summaries.

The remaining functions in this module are internal helpers for section parsing, heading handling, chunk assembly, and fallback summarization.

### `server.openai_client`

`EmbeddingClient`
Protocol for embedding generation.

`ChatModel`
Protocol for chat completion with optional tool execution.

`DocumentSummarizer`
Protocol for document summarization.

`OpenAIChatModel`
Primary chat model implementation using the OpenAI Chat Completions API and function calling.

`EchoChatModel`
Offline fallback model used when no API key is configured.

`OpenAIEmbeddingClient`
Embedding client using the OpenAI embeddings API.

`OpenAIDocumentSummarizer`
LLM-based document summarizer using OpenAI chat completions.

`SimpleDocumentSummarizer`
Very basic local fallback summarizer.

`transcribe_audio`
Speech-to-text integration using the OpenAI audio transcription API.

`synthesize_speech`
Text-to-speech integration using the OpenAI speech API.

`run_search_agent`
Dedicated OpenAI-backed search sub-agent for live web lookups.

`build_chat_model`
Factory selecting `OpenAIChatModel` or `EchoChatModel`.

`build_embedding_client`
Factory creating the embedding client if OpenAI is configured.

`build_document_summarizer`
Factory creating the document summarizer if OpenAI is configured.

### `server.schemas`

`MessagePayload`
API DTO for a conversation message.

`ConversationSummary`
API DTO for conversation list responses.

`ConversationDetail`
API DTO for full conversation responses.

`ChatRequest`
API DTO for chat requests, including editing, project selection, search-agent toggling, and canvas options.

`ChatResponse`
API DTO for chat replies and updated conversation state.

`CanvasUpdateRequest`
API DTO for canvas updates.

`CanvasState`
API DTO for canvas state responses.

`RenameConversation`
API DTO for conversation rename requests.

`TextToSpeechRequest`
API DTO for text-to-speech requests.

`ProjectPayload`
API DTO for project responses.

`ProjectUpsert`
API DTO for project create/update requests.

`MoveConversation`
API DTO for moving a conversation to another project.

`SearchAgentToggle`
API DTO for enabling or disabling the web-search agent.

`SearchAgentStatus`
API DTO for search-agent status responses.

`DocumentSummary`
API DTO for document list responses.

`DocumentDetail`
API DTO for full document responses.

`DocumentChunk`
API DTO for document chunk responses.

`SyncFileMeta`
API DTO for synced file metadata.

`SyncFileDetail`
API DTO for synced file content and metadata.

`SyncFileCreate`
API DTO for creating synced files.

`SyncFileUpdate`
API DTO for updating synced files.

`InterruptAssistantRequest`
API DTO for truncating the last assistant response after TTS interruption.

`MessageBranchSelect`
API DTO for selecting a different user-message branch.

## Proposed Java Package Layout

### `net.stoerr.minichatgpt`

`MiniChatGptApplication`
Spring Boot entry point.

### `net.stoerr.minichatgpt.config`

`MiniChatGptProperties`
Top-level configuration properties mapped from `application.yml` or environment variables.

`ServerProperties`
Server-specific settings such as static content location and database path.

`AuthProperties`
Main application token settings.

`SyncProperties`
Sync token and file size limit settings.

`OpenAiProperties`
OpenAI and Spring AI related settings, including chat model, embedding model, TTS voice, TTS format, and summarizer tier/model.

`AiConfiguration`
Creates Spring AI beans for chat, embeddings, transcription, speech synthesis, and optional search-agent integration.

`PersistenceConfiguration`
Creates JPA, datasource, entity-manager, and transaction wiring.

`WebConfiguration`
Registers static resource handling and MVC-related settings.

`FlywayConfiguration`
Configures Flyway migration startup behavior and any H2-specific migration settings.

### `net.stoerr.minichatgpt.auth`

`AppTokenAuthenticationFilter`
Servlet filter that validates `X-APP-TOKEN` for protected API routes.

`SyncTokenAuthenticationFilter`
Servlet filter that validates `X-Sync-Token` for sync API routes.

`AuthenticationFailureHandler`
Converts token failures into consistent `401` API responses.

### `net.stoerr.minichatgpt.controller`

`HomeController`
Serves `/` and `/favicon.ico`.

`HealthController`
Serves the health endpoint.

`ConversationController`
Handles conversation listing, detail, rename, move, delete, interrupt, branch selection, compacting, and canvas update endpoints.

`ChatController`
Handles `/api/chat`.

`ProjectController`
Handles project CRUD endpoints.

`DocumentController`
Handles project document list, detail, chunk list, upload, and delete endpoints.

`SyncFileController`
Handles synced knowledge-base file CRUD endpoints.

`AudioController`
Handles transcription and text-to-speech endpoints.

### `net.stoerr.minichatgpt.dto`

`MessageDto`
Java representation of `MessagePayload`.

`ConversationSummaryDto`
Java representation of `ConversationSummary`.

`ConversationDetailDto`
Java representation of `ConversationDetail`.

`ChatRequestDto`
Java representation of `ChatRequest`.

`ChatResponseDto`
Java representation of `ChatResponse`.

`CanvasUpdateRequestDto`
Java representation of `CanvasUpdateRequest`.

`CanvasStateDto`
Java representation of `CanvasState`.

`RenameConversationRequestDto`
Java representation of `RenameConversation`.

`TextToSpeechRequestDto`
Java representation of `TextToSpeechRequest`.

`ProjectDto`
Java representation of `ProjectPayload`.

`ProjectUpsertRequestDto`
Java representation of `ProjectUpsert`.

`MoveConversationRequestDto`
Java representation of `MoveConversation`.

`SearchAgentToggleDto`
Java representation of `SearchAgentToggle`.

`SearchAgentStatusDto`
Java representation of `SearchAgentStatus`.

`DocumentSummaryDto`
Java representation of `DocumentSummary`.

`DocumentDetailDto`
Java representation of `DocumentDetail`.

`DocumentChunkDto`
Java representation of `DocumentChunk`.

`SyncFileMetaDto`
Java representation of `SyncFileMeta`.

`SyncFileDetailDto`
Java representation of `SyncFileDetail`.

`SyncFileCreateRequestDto`
Java representation of `SyncFileCreate`.

`SyncFileUpdateRequestDto`
Java representation of `SyncFileUpdate`.

`InterruptAssistantRequestDto`
Java representation of `InterruptAssistantRequest`.

`MessageBranchSelectDto`
Java representation of `MessageBranchSelect`.

### `net.stoerr.minichatgpt.model`

`ProjectEntity`
Persistent project record.

`ConversationEntity`
Persistent conversation record, including project assignment, search-agent flag, and canvas metadata.

`MessageEntity`
Persistent message record with parent/active-child tree references and metadata.

`DocumentEntity`
Persistent document record with summary, embedding, and linked knowledge-base file id.

`DocumentChunkEntity`
Persistent chunk record with summary and embedding.

`KnowledgeBaseFileEntity`
Persistent synced file record containing path, md5, size, and binary content.

`ConversationMessageView`
Read model representing a message plus computed branch-navigation fields.

`MessageMetadataEmbeddable`
Structured JPA component for message metadata fields that should not remain raw maps.

`EmbeddingVectorConverter`
JPA attribute converter that maps embedding vectors between Java collections and H2 column storage.

`JsonMapConverter`
JPA attribute converter for metadata maps and tool-call payloads stored as JSON text.

### `net.stoerr.minichatgpt.repository`

`ProjectRepository`
Data access for projects.

`ConversationRepository`
Data access for conversations.

`MessageRepository`
Data access for messages and branch selection updates.

`DocumentRepository`
Data access for documents.

`DocumentChunkRepository`
Data access for document chunks and similarity-search reads.

`KnowledgeBaseFileRepository`
Data access for synced files.

`ConversationMessageRepository`
Custom repository for conversation tree traversal, branch-selection updates, and other queries awkward to express as plain derived JPA methods.

`DocumentSearchRepository`
Custom repository for document and chunk similarity-search queries.

`FlywayMigrationSupport`
Optional support component for startup validation or migration-related bootstrap checks.

### `net.stoerr.minichatgpt.service`

`ConversationService`
Core conversation lifecycle operations such as create, rename, move, delete, load detail, and compact history.

`ChatService`
Main chat orchestration service. Builds prompts, injects system messages, manages branching, calls Spring AI chat models, executes tools, persists assistant replies, and prepares the response DTO.

`ProjectService`
Project CRUD and validation rules.

`CanvasService`
Encapsulates reading and updating shared conversation canvas state.

`DocumentService`
Handles document ingestion, listing, lookup, deletion, and linked document updates.

`DocumentChunkingService`
Ports the markdown/text chunking algorithm from `server.document_processing`.

`DocumentSearchService`
Computes embeddings, performs similarity search across document chunks and fallback documents, and formats retrieval results for chat tools.

`KnowledgeBaseFileService`
Handles synced file CRUD, path normalization, md5 validation, and linkage to documents.

`AudioService`
Coordinates transcription and text-to-speech use cases.

`SearchAgentService`
Encapsulates live web-search execution for the optional search sub-agent.

`ConversationSummaryService`
Generates compact-history summaries for `/compact`.

`TitleGenerationService`
Generates short titles for newly created conversations.

`PromptAssemblyService`
Builds the full prompt from system prompt, speech prompt, canvas content, tool instructions, and prior messages.

`ToolExecutionService`
Registers and executes chat tools such as current datetime, document search, canvas update, and search-agent invocation.

`RequestLoggingService`
Writes request/response log files when logging is enabled.

`ModelLoggingService`
Writes model request/response log files when enabled.

`DatabaseInitializationService`
Coordinates any post-migration bootstrap work that should happen after Flyway has created the schema, such as ensuring the default project exists.

### `net.stoerr.minichatgpt.ai`

`ChatClientFacade`
Abstraction over Spring AI chat interactions used by the application.

`SpringAiChatService`
Primary chat implementation using Spring AI chat client APIs and tool calling.

`OfflineEchoChatService`
Fallback chat implementation when no AI provider is configured.

`EmbeddingService`
Abstraction for text embeddings.

`SpringAiEmbeddingService`
Spring AI-based embedding implementation.

`DocumentSummarizer`
Abstraction for document summarization.

`SpringAiDocumentSummarizer`
LLM-based summarizer implementation.

`SimpleDocumentSummarizer`
Fallback summarizer implementation.

`SpeechTranscriptionService`
Abstraction for audio transcription.

`OpenAiSpeechTranscriptionService`
OpenAI-backed transcription implementation exposed through Spring AI or direct API integration.

`TextToSpeechService`
Abstraction for speech synthesis.

`OpenAiTextToSpeechService`
OpenAI-backed TTS implementation exposed through Spring AI or direct API integration.

`SearchAgentClient`
Abstraction for the dedicated live-search model call.

`OpenAiSearchAgentClient`
Implementation of the search agent using OpenAI search-capable models.

### `net.stoerr.minichatgpt.mapper`

`ConversationMapper`
Maps conversation entities and read models to API DTOs.

`ProjectMapper`
Maps project entities to API DTOs.

`DocumentMapper`
Maps document entities and chunk entities to API DTOs.

`SyncFileMapper`
Maps synced file entities to API DTOs.

### `net.stoerr.minichatgpt.support`

`MarkdownChunk`
Value object representing a chunked document section.

`SearchToolRun`
Value object capturing a search-agent invocation and answer for message metadata.

`ToolCallRecord`
Value object representing persisted tool-call metadata.

`HashingUtils`
MD5 helper utilities.

`PathNormalizationUtils`
Relative-path validation and normalization helpers for synced files.

`TextDecodingUtils`
UTF-8 and lossy text decoding helpers for uploaded files.

`TimeProvider`
Abstraction for current timestamp generation to improve testability.

`UuidProvider`
Abstraction for id generation where deterministic tests are useful.

`H2JsonSupport`
Utility methods for consistent JSON serialization/deserialization into H2 text columns.

### `net.stoerr.minichatgpt.exception`

`ResourceNotFoundException`
Raised when projects, conversations, documents, chunks, or files are missing.

`BadRequestException`
Raised for invalid client inputs such as empty names, invalid edit targets, invalid paths, or md5 mismatches.

`UnauthorizedException`
Raised when the required auth header is missing or invalid.

`GlobalExceptionHandler`
Maps application exceptions to the current HTTP response format.

## Mapping Notes

### App-level decomposition

The Python `server.app` module should not map to a single Java class. Its responsibilities should be split roughly as follows:

- Endpoint methods to controllers.
- Validation and business rules to services.
- FastAPI dependency providers to Spring beans.
- Middleware to servlet filters or interceptors.
- Serialization helpers to mapper classes.
- Nested helper functions to dedicated support or service classes.

### Persistence choice

The target persistence stack is:

- H2 as the embedded application database
- Flyway for schema creation and schema evolution
- Spring Data JPA for entity persistence and repository access

The Python code uses manual SQLite access and stores embeddings as JSON arrays in the database. In the Spring port, that should translate to:

- JPA entities for the main aggregate tables
- Flyway migration scripts for all schema creation and upgrades
- JSON stored in H2 text columns where needed for message metadata, tool calls, and embedding vectors
- custom repositories or explicit JPQL/native queries for message-tree traversal and document similarity search

This is a deliberate change from the Python persistence style, not a direct line-by-line port.

### Spring AI scope

Spring AI should own the chat model and embedding integration. Speech, TTS, and the special search-agent path may still require direct OpenAI client usage if Spring AI support is incomplete for the exact feature set. The abstraction layer above keeps that decision localized.

### H2 implications

H2 is acceptable here because you explicitly want an embedded in-process database and want to use JPA from the start. It should be treated as the primary target database for this port, not just a test database.

The main design implication is that advanced database-native vector search is not the first implementation target. Embeddings should initially be stored in ordinary columns and similarity scoring can remain application-side, mirroring the current Python behavior.

### DTO stability

The REST DTOs should initially stay very close to the Python `server.schemas` contracts so the existing frontend in `static/` can continue working during the backend migration.

## First Concrete Implementation Milestone

After this document, the next implementation step should be:

1. Create Maven `src/main/java` and `src/main/resources`.
2. Add `MiniChatGptApplication`.
3. Add configuration property classes under `net.stoerr.minichatgpt.config`.
4. Add Flyway baseline migrations under `src/main/resources/db/migration`.
5. Add DTO classes under `net.stoerr.minichatgpt.dto`.
6. Add JPA entities, converters, and repositories.
7. Add empty controllers and services matching the class list above.

## Implementation hints

Use Context7 to look up Spring AI methods. Use Chat Client API (ChatClient) and @Tool for tools etc.