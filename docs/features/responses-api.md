# Responses API for the main assistant

The main assistant supports OpenAI Responses alongside the existing Spring AI
Chat Completions client. Set these environment variables and restart the app:

```sh
export OPENAI_CHAT_MODEL=gpt-6-astra
export OPENAI_CHAT_API=auto
export OPENAI_REASONING_EFFORT=high
```

The equivalent `minichatgpt.conf` settings are:

```ini
[openai]
model = gpt-6-astra
chat_api = auto
reasoning_effort = high
```

`OPENAI_CHAT_API` / `chat_api` accepts:

| Value | Behavior |
| --- | --- |
| `auto` (default) | Responses for reasoning-capable models (o1/o3/o4 families, `gpt-5.2*` and `gpt-6*` incl. solver variants like `gpt-6.2-sol-healthcare` and `gpt-6-astra*`); Chat Completions for other models (e.g. `gpt-4o-mini`). |
| `responses` | Explicitly select Responses, including for other compatible models or proxy aliases. |
| `chat-completions` | Keep the existing Spring AI chat client. Rejected for reasoning-capable models because application tools require Responses. |

Reasoning-capable models do not support reasoning effort `none`; that
configuration is rejected at startup. Leaving effort empty omits the option and
uses the API default. The Responses request uses `reasoning.effort`, not
`reasoning_effort`.

The Responses route applies both to the server-default chat client and to the
per-request OpenAI provider override (browser/conversation settings); Anthropic
always stays on chat completions.

The adapter uses Spring RestClient and the existing Spring AI annotated tools;
no additional SDK dependency is required. It sends requests to `/v1/responses`
under `OPENAI_BASE_URL` (default `https://api.openai.com`). As with the existing
Spring AI base URL, configure the server root, not an endpoint ending in `/v1/responses`.
The existing API key is sent as a bearer token.

System, user and assistant text plus historical function calls and results are
translated from the existing prompt. During each reply, all response output items
are retained for subsequent tool rounds, including encrypted reasoning content.
Requests use `store: false` and request `reasoning.encrypted_content`, so the loop
does not require server-stored responses or `previous_response_id`. No Responses
IDs or reasoning items are persisted in the local conversation database.

Multiple function calls in one response execute sequentially through Spring AI
callbacks. Tool schemas use explicit `strict: false` to preserve existing schema
semantics. A reply is limited to 16 tool rounds; unknown/malformed calls and
incomplete responses fail instead of executing their tools or returning partial
answers. HTTP and tool failures propagate without replaying the workflow.
Completed tool side effects are not rolled back if a later request fails.
Text refusals are returned as assistant text.

Optional model logs contain each round's request and response when
`MINICHATGPT_SERVER_MODEL_LOG_DIR` is configured. The frontend and public REST API
are unchanged. Summarization, other advisor calls, speech and
embeddings retain their existing clients and separate model settings.

The search subagent (`ask_search_agent`) always uses the Responses API with the
hosted `web_search` tool (`OpenAiResponsesSearchAgentClient`), independent of
`chat_api`. `search_model` / `OPENAI_SEARCH_MODEL` (default `gpt-6-luna`) must be a
normal Responses-capable model; Chat-Completions-only `*-search-preview` /
`*-search-api` models do not work.

Protocol tests use a mocked HTTP server; they do not call a paid model.

References:

- [OpenAI reasoning models](https://developers.openai.com/api/docs/guides/reasoning)
- [OpenAI function calling](https://developers.openai.com/api/docs/guides/function-calling)
