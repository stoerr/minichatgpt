# Planned Unit Tests

The current Java codebase already has useful integration coverage through
`ApiIntegrationTest`, but it still lacks focused unit tests around the parts of
the code that contain the most logic.

That means the current test setup is good at catching end-to-end regressions,
but weaker at quickly showing which internal component broke and why. The best
next step is to add unit tests for the services and helpers that are logic-heavy,
stateful, or responsible for format conversion.

## Recommendation Summary

Highest-value unit tests:

- `ConversationService`
- `DocumentChunkingService`
- `PromptAssemblyService`
- `ToolExecutionService`
- `DocumentSearchService`
- `OpenAiSearchAgentClient`
- JSON converters

Lower-priority but still useful:

- `TitleGenerationService`
- selected pure-logic parts of `DocumentService`
- `AuthenticationFailureHandler`

If only a small first batch is added, the best starting point is:

1. `ConversationService`
2. `DocumentChunkingService`
3. `PromptAssemblyService`

These three would protect the most important logic with relatively little setup.

## Detailed Recommendations

### `ConversationService`

File:

- `src/main/java/net/stoerr/minichatgpt/service/ConversationService.java`

Recommended tests:

- `activePath`
- `branchInfo`
- `findEditableMessage`
- `selectUserMessage`
- `interruptLastAssistant`

Why:

This class contains the densest message-tree and conversation-state logic in the
application. It is also the area most likely to regress in subtle ways, because
branching behavior, active-child selection, compacting, and interruption all
depend on internal consistency rather than just HTTP wiring.

These tests should verify:

- correct traversal of active message paths
- correct sibling branch numbering
- correct validation of editable messages
- correct branch switching when selecting a user message
- correct truncation/deletion behavior during interruption

### `DocumentChunkingService`

File:

- `src/main/java/net/stoerr/minichatgpt/service/DocumentChunkingService.java`

Recommended tests:

- markdown heading splitting
- heading inheritance
- oversized chunk splitting
- plain-text fallback behavior
- summary generation shape for chunks

Why:

This is almost pure logic and therefore ideal for unit testing. It has clear
inputs and outputs, little framework coupling, and a relatively high chance of
quiet behavioral regressions if chunk boundaries change.

These tests should verify:

- sections are split where expected
- headings are preserved or inherited correctly
- large content gets subdivided predictably
- plain text without markdown still produces usable chunk output

### `PromptAssemblyService`

File:

- `src/main/java/net/stoerr/minichatgpt/service/PromptAssemblyService.java`

Recommended tests:

- message-role conversion
- metadata conversion
- tool-call conversion
- tool-instruction insertion
- canvas/system prompt injection
- ordering of generated prompt messages

Why:

This class defines the prompt contract sent into Spring AI. If it drifts, the
application may still compile and even return responses, but tool calling or
conversation continuity can silently degrade.

These tests should verify:

- user / assistant / tool messages become the right Spring AI message types
- metadata survives conversion correctly
- tool call payloads are represented correctly
- canvas and system prompts are injected only when expected
- final prompt ordering matches the intended conversation flow

### `ToolExecutionService`

File:

- `src/main/java/net/stoerr/minichatgpt/service/ToolExecutionService.java`

Recommended tests:

- `current_datetime`
- `search_documentstore`
- `update_canvas`
- `ask_search_agent`

Why:

Each tool method is small, but collectively they define how the model interacts
with the application. These are good candidates for direct unit tests because
they can be exercised without the full HTTP or AI stack.

These tests should verify:

- expected JSON shape from document search
- `topK` clamping behavior
- canvas updates call the conversation service correctly
- `searchRuns` are appended with the expected data

### `DocumentSearchService`

File:

- `src/main/java/net/stoerr/minichatgpt/service/DocumentSearchService.java`

Recommended tests:

- cosine-similarity ranking
- `topK` truncation
- empty embedding handling
- chunk-result preference
- document fallback when chunk results are absent

Why:

Search ranking is application logic, not framework wiring. It should be tested
deterministically with mocked repositories and fixed embeddings.

These tests should verify:

- higher-similarity results sort first
- empty or degenerate vectors do not break ranking
- the service returns chunk matches first when present
- document-level fallback behaves predictably

### `OpenAiSearchAgentClient`

File:

- `src/main/java/net/stoerr/minichatgpt/ai/OpenAiSearchAgentClient.java`

Recommended tests:

- request construction
- empty response handling
- error-path logging
- non-empty response extraction

Why:

This code talks directly to the OpenAI API boundary and includes request/response
logging behavior. Unit tests here would catch mistakes in request shape and
logging without needing live provider calls.

These tests should verify:

- the request contains the intended system and user messages
- empty provider responses return an empty string
- provider exceptions trigger error-log writes
- successful responses extract the first completion text correctly

### JSON Converters

Files:

- `src/main/java/net/stoerr/minichatgpt/model/MessageMetadataConverter.java`
- `src/main/java/net/stoerr/minichatgpt/model/ToolCallSpecListConverter.java`
- `src/main/java/net/stoerr/minichatgpt/model/EmbeddingVectorConverter.java`

Recommended tests:

- round-trip serialization/deserialization
- empty input handling
- malformed input failure behavior

Why:

These classes protect persistence compatibility. If they drift, existing H2 rows
may stop loading correctly or data may be silently reshaped.

These tests should verify:

- expected record values survive a round trip
- empty database values become the correct default objects
- malformed JSON fails in the way the application now expects

### `AuthenticationFailureHandler`

File:

- `src/main/java/net/stoerr/minichatgpt/auth/AuthenticationFailureHandler.java`

Recommended tests:

- response status
- response content type
- exact JSON body shape

Why:

This is not complex, but it is a stable API boundary and easy to verify with a
small unit test.

### `TitleGenerationService`

File:

- `src/main/java/net/stoerr/minichatgpt/service/TitleGenerationService.java`

Recommended tests:

- first-line extraction
- word limiting
- whitespace normalization
- empty input fallback

Why:

This is simple logic, so it is lower priority, but it is also cheap to cover.

### Selected `DocumentService` Logic

File:

- `src/main/java/net/stoerr/minichatgpt/service/DocumentService.java`

Recommended tests:

- filename sanitization
- unique path generation
- readable-text validation

Why:

Most of `DocumentService` is orchestration around repositories and AI services,
so it is less attractive for narrow unit tests. The parts worth isolating are
the pure helper behaviors that affect file naming and validation.

## Recommended First Wave

If work starts incrementally, the best first set is:

1. `ConversationService`
2. `DocumentChunkingService`
3. `PromptAssemblyService`

Reason:

- they cover the most logic-heavy parts of the code
- they protect core chat behavior
- they can be tested without much infrastructure
- regressions there are likely to be subtle and expensive to debug through only
  integration tests

## Testing Style

Recommended style for these new unit tests:

- keep them deterministic
- avoid live OpenAI calls
- use mocks only where collaboration matters
- prefer direct construction of small service objects when possible
- use fixed timestamps, vectors, and message trees in assertions

The integration tests should remain in place. These unit tests are intended to
complement them, not replace them.
