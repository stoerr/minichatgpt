# ADR-004: In-Process Tool Execution via Spring AI

**Status:** Proposed (Pending Confirmation)
**Date:** 2026-04-17
**Triggered by:** Q-3 (No Architecture Decision Records exist for five key decisions) — Decision #3: In-process tool execution via Spring AI @Tool

---

## Context

The application provides AI-callable tools to the chat model: `current_datetime`, `search_documentstore`, `update_canvas`, `ask_search_agent`, `search_memory`, `save_memory`. These tools are registered via Spring AI's `@Tool` annotation and executed within the same JVM process as the application.

**Current Implementation:**
- Tools are implemented as static inner classes in `ToolExecutionService` (e.g., `CurrentDateTimeTools`, `CanvasTools`).
- Each tool is a method annotated with `@Tool`, managed by Spring AI's framework.
- Tool execution is synchronous and in-process: the model invokes the tool, the JVM executes it, and the result is injected back into the conversation.
- There is no service boundary between the application and the tools; they share the same database context and transaction.

**Why This Matters:**
Tool execution architecture affects latency, scalability, reliability, and testing complexity. Alternatives include:
1. External tool services (microservices, separate processes).
2. Tool execution proxy (external service that manages tool invocation).
3. Async tool execution (queue-based).

---

## Decision

**Execute all application tools in-process within the Spring application using Spring AI's `@Tool` annotation pattern.**

Tools are implemented as Spring-managed beans (or inner classes) and invoked synchronously during chat completion. Tool results are available within the same transaction and immediately returned to the model.

---

## Consequences

### Positive
- **Low latency:** tool invocation is immediate (no network round-trip or serialization overhead).
- **Transaction safety:** tools execute within the same database transaction as the chat request, ensuring ACID properties within that transaction. (Note: this does not prevent cross-request conflicts like the canvas race condition in ADR-001, which occurs between separate HTTP requests and thus separate transactions.)
- **Simple implementation:** no service boundary management, no inter-process communication protocol, no deployment coordination.
- **Easy testing:** tools can be unit-tested in isolation or integration-tested with the chat flow.
- **Direct access to application state:** tools can access and modify database state directly via repositories.

### Negative
- **Scaling constraint:** tools cannot be horizontally scaled separately from the application. A tool that becomes slow will block the entire chat response.
- **Resource contention:** tool execution competes with HTTP handling for the same thread pool; a long-running tool will block other requests.
- **Deployment coupling:** tools and application must be deployed together; cannot update a tool without redeploying the entire application.
- **Single failure domain:** a tool exception can fail the entire chat request; tool failures are not isolated.
- **Testing complexity:** tools that depend on external services (e.g., `ask_search_agent` calling OpenAI) must mock those dependencies in tests.

### Neutral
- **Development convenience:** developers can add new tools by simply adding a `@Tool`-annotated method without managing new service deployments.

---

## Arc42 Impact

| Section | Impact |
|---------|--------|
| §04 Solution Strategy | In-process execution is part of the "lightweight, single-process" deployment model. |
| §05 Building Block View | `ToolExecutionService` provides the tool registry and dispatch logic. Tools are sub-components of the chat orchestration layer. |
| §06 Runtime View | Chat completion runtime scenario includes synchronous tool invocation with result injection. |
| §08 Crosscutting Concepts | Error handling, transaction management, and tool isolation are architectural concerns. |

---

## Alternatives Considered

### Alternative 1: External Tool Services (Microservices)
- **Description:** Each tool (or group of tools) runs as a separate service. The application invokes tools via REST or RPC.
- **Rejected because:** Adds significant operational complexity (multiple services to deploy, manage, and monitor). Not justified for single-user, lightweight deployment. Increases latency due to network round-trips.

### Alternative 2: Tool Execution Proxy
- **Description:** A separate "tool executor" service manages tool invocation. The application sends tool requests to the proxy and polls for results (async).
- **Rejected because:** Adds operational complexity and latency without clear benefit for single-user deployment. Harder to debug; requires inter-process communication.

### Alternative 3: Async Tool Execution (Queue-Based)
- **Description:** Tool requests are placed on a queue (e.g., Kafka, RabbitMQ); tools are executed asynchronously by dedicated workers.
- **Rejected because:** Adds latency (user must wait for tool result before response completes) and complexity (queue management, error handling). Not suitable for real-time chat interaction.

### Alternative 4: Client-Side Tool Execution
- **Description:** Move some tools (e.g., `current_datetime`, `search_documentstore`) to the client; the client executes them and sends results back to the server.
- **Rejected because:** Complicates client-server contract and increases client complexity. Backend tools (like database access) cannot be moved to client.

---

## References

- **Source:** Q-3 (No Architecture Decision Records exist for five key decisions) — Decision #3: In-process tool execution via Spring AI @Tool
- **Source:** Q-AR-1 (Spring AI @Tool annotation mechanism works as documented) — confirms that Spring AI supports in-process `@Tool` execution
- **Source documents:**
  - `docs/Actions.md` — describes all application tools and their implementations
  - `ToolExecutionService.java` — central tool registry and Spring AI integration
  - Spring AI context7 documentation — @Tool annotation and framework behavior

---

## Related ADRs

- ADR-001: Canvas Conflict Resolution — `update_canvas` is an in-process tool; the transaction safety provided by in-process execution does not prevent the cross-request canvas conflicts documented in ADR-001.
- Future ADR candidates: tool error handling policy, tool timeout strategy, tool performance monitoring.

---

## Follow-Up Actions

1. **Document tool performance characteristics:** add to `docs/API.md` or architecture notes the latency expectations for each tool.
2. **Add tool instrumentation:** consider adding tracing/metrics to tool execution to identify performance bottlenecks.
3. **If scaling is needed:** create an ADR to supersede this decision, evaluating extraction of long-running tools (e.g., `ask_search_agent`) to external services.
