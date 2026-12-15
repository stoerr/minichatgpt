import { apiRequest } from "./api-client.js";
import { alertAndLogError, logError, logEvent } from "./activity-log.js";
import { modalRefs, selectors } from "./selectors.js";
import { state } from "./state.js";
import { escapeHtml, getLogSnippet, splitTextIntoSentences } from "./utils.js";
import {
  loadDocumentsForProject,
  renderProjectList,
  selectProject,
  showConversationView,
  updateConversationProjectLabel,
  updateSelectedProjectLabel,
} from "./projects.js";
import { getSpeechSystemPromptForRequest } from "./settings.js";
import { maybeSpeakAssistantReply } from "./voice-controls.js";
import { setupMaximizeEditor } from "./maximize-editor.js";
import { applyCanvasFromChatResponse, loadCanvasFromConversation, resetCanvasForNewConversation } from "./canvas.js";
import { notifyAdvisorsOfNewMessages, reloadAdvisorsForActiveProject } from "./advisors.js";
import { readUrlState, updateUrl } from "./router.js";

let conversationListRequestId = 0;

// Opens the maximize overlay on the chat message input (set up in the chat init below).
let openMessageInputMaximize = null;
// Message text loaded by a per-message "⤢" button; null unless the maximize overlay was opened that way.
let maximizedMessageText = null;

// State for the per-message "Vorlesen" (read-aloud) feature. Playback speaks the
// message sentence by sentence via the browser's speechSynthesis and highlights
// the sentence currently being read in yellow (`read-aloud-highlight`), scrolling
// the message into view. A single read-aloud session is active at a time.
const readAloud = {
  messageId: null,
  sessionId: null,
  index: -1,
  sentenceMarks: [], // <mark> elements currently highlighted
  wrapperReading: false, // whole-body fallback highlight active
  button: null, // the Vorlesen button of the active session, if any
  target: null, // {getRoot, getBody, scroll} of the active session (message or canvas)
  segments: [], // speakable units of the active session
  startFrom: null, // set by a click to make the running session jump to a segment
};

function updateFavoriteConversationUi() {
  const button = selectors.favoriteConversationBtn;
  if (!button) {
    return;
  }
  const hasConversation = !!state.conversationId;
  const isFavorite = hasConversation && !!state.conversationFavorite;
  button.disabled = !hasConversation;
  button.classList.toggle("is-favorite", isFavorite);
  button.innerHTML = isFavorite ? "&#9733;" : "&#9734;";
  button.title = isFavorite ? "Remove from favorites" : "Add to favorites";
  button.setAttribute("aria-label", button.title);
  button.setAttribute("aria-pressed", isFavorite ? "true" : "false");
}

function getSearchAgentModal() {
  if (!selectors.searchAgentModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.searchAgent) {
    modalRefs.searchAgent = new window.bootstrap.Modal(selectors.searchAgentModal);
  }
  return modalRefs.searchAgent;
}

function getMoveConversationModal() {
  if (!selectors.moveConversationModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.moveConversation) {
    modalRefs.moveConversation = new window.bootstrap.Modal(selectors.moveConversationModal);
  }
  return modalRefs.moveConversation;
}

function setChatThinking(isThinking) {
  const spinner = selectors.chatSpinner;
  if (!spinner) return;
  if (isThinking) {
    spinner.classList.remove("d-none");
  } else {
    spinner.classList.add("d-none");
  }
}

// Entfernt Container-Direktiven (:::name{...} ... :::), auch wenn sie inline neben Text stehen; der Text bleibt erhalten.
export function stripDirectiveFences(content) {
  return (content || "")
    .replace(/:::[\w-]+(\{[^}\n]*\})?/g, "")
    .replace(/[ \t]*:::[ \t]*$/gm, "");
}

// Render Markdown to sanitized HTML. Uses `marked` + DOMPurify when available,
// otherwise a small fallback renderer; always falls back to escaped text.
export function markdownToSafeHtml(content) {
  content = stripDirectiveFences(content);
  const hasMarked =
    typeof window.marked === "function" ||
    (window.marked && typeof window.marked.parse === "function");
  const hasPurify =
    window.DOMPurify &&
    (typeof window.DOMPurify.sanitize === "function" ||
      (window.DOMPurify.default && typeof window.DOMPurify.default.sanitize === "function"));
  const sanitize = (rawHtml) => {
    if (!hasPurify) {
      return rawHtml;
    }
    const purify = window.DOMPurify.sanitize ? window.DOMPurify : window.DOMPurify.default;
    return purify.sanitize(rawHtml);
  };
  if (hasMarked) {
    try {
      const rawHtml =
        typeof window.marked === "function"
          ? window.marked(content || "")
          : window.marked.parse(content || "");
      return sanitize(rawHtml);
    } catch (e) {
      // fall through to escaped plain text
    }
  } else {
    try {
      return sanitize(simpleMarkdownToHtml(content || ""));
    } catch (e) {
      // fall through to escaped plain text
    }
  }
  return escapeHtml(content).replace(/\n/g, "<br>");
}

function showSearchAgentResult(searchTask, answer) {
  const normalizedQuestion = (searchTask || "").trim() || "[No search task provided]";
  const normalizedAnswer = (answer || "").trim() || "[No answer returned]";
  if (selectors.searchAgentQuestion) {
    selectors.searchAgentQuestion.innerHTML = markdownToSafeHtml(normalizedQuestion);
  }
  if (selectors.searchAgentAnswer) {
    selectors.searchAgentAnswer.innerHTML = markdownToSafeHtml(normalizedAnswer);
  }
  const modal = getSearchAgentModal();
  if (modal) {
    modal.show();
    return;
  }
  alert(`Search task:\n${normalizedQuestion}\n\nAnswer:\n${normalizedAnswer}`);
}

export function updateSearchAgentToggleUi() {
  if (!selectors.searchToolToggle) return;
  let displayValue = state.searchAgentEnabled;
  if (!state.conversationId && state.pendingSearchAgentEnabled !== null) {
    displayValue = state.pendingSearchAgentEnabled;
  }
  selectors.searchToolToggle.checked = !!displayValue;
  selectors.searchToolToggle.disabled = false;
  selectors.searchToolToggle.title = state.conversationId ? "" : "Applies when the next reply is sent.";
}

function updateMemoryControlsUi() {
  const scope = state.memoryScope || "none";
  const enabled = scope !== "none";
  if (selectors.memoryScopeSelect) {
    selectors.memoryScopeSelect.value = scope;
    selectors.memoryScopeSelect.disabled = false;
    selectors.memoryScopeSelect.title = state.conversationId ? "" : "Applies when the next reply is sent.";
  }
  if (selectors.automaticMemoryReadGroup) {
    selectors.automaticMemoryReadGroup.classList.toggle("d-none", !enabled);
  }
  if (selectors.automaticMemoryReadToggle) {
    selectors.automaticMemoryReadToggle.checked = enabled && !!state.automaticMemoryRead;
    selectors.automaticMemoryReadToggle.disabled = !enabled;
    selectors.automaticMemoryReadToggle.title = enabled
      ? state.conversationId
        ? ""
        : "Applies when the next reply is sent."
      : "Enable Memory first.";
  }
  if (selectors.memoryWriteGroup) {
    selectors.memoryWriteGroup.classList.toggle("d-none", !enabled);
  }
  if (selectors.memoryWriteToggle) {
    selectors.memoryWriteToggle.checked = enabled && !!state.memoryWriteEnabled;
    selectors.memoryWriteToggle.disabled = !enabled;
    selectors.memoryWriteToggle.title = enabled
      ? state.conversationId
        ? ""
        : "Applies when the next reply is sent."
      : "Enable Memory first.";
  }
}

function applyConversationMemorySettings(payload = {}) {
  state.memoryScope = payload.memory_scope || "none";
  state.automaticMemoryRead = !!payload.automatic_memory_read;
  state.memoryWriteEnabled = !!payload.memory_write_enabled;
  updateMemoryControlsUi();
}

function applyConversationFavorite(payload = {}) {
  state.conversationFavorite = !!payload.favorite;
  updateFavoriteConversationUi();
}

async function setMemorySettings(nextSettings = {}) {
  const previous = {
    memoryScope: state.memoryScope,
    automaticMemoryRead: state.automaticMemoryRead,
    memoryWriteEnabled: state.memoryWriteEnabled,
  };
  state.memoryScope = nextSettings.memoryScope ?? state.memoryScope ?? "none";
  if (state.memoryScope === "none") {
    state.automaticMemoryRead = false;
    state.memoryWriteEnabled = false;
  } else {
    state.automaticMemoryRead = !!(nextSettings.automaticMemoryRead ?? state.automaticMemoryRead);
    state.memoryWriteEnabled = !!(nextSettings.memoryWriteEnabled ?? state.memoryWriteEnabled);
  }
  updateMemoryControlsUi();
  if (!state.conversationId) {
    logEvent("Memory settings will apply when the next reply is sent.");
    return;
  }
  try {
    const response = await apiRequest(`/conversations/${state.conversationId}/memory-settings`, {
      method: "POST",
      body: JSON.stringify({
        memory_scope: state.memoryScope,
        automatic_memory_read: state.automaticMemoryRead,
        memory_write_enabled: state.memoryWriteEnabled,
      }),
    });
    applyConversationMemorySettings(response);
    logEvent(`Memory mode updated to ${state.memoryScope}.`, "success");
  } catch (error) {
    state.memoryScope = previous.memoryScope;
    state.automaticMemoryRead = previous.automaticMemoryRead;
    state.memoryWriteEnabled = previous.memoryWriteEnabled;
    updateMemoryControlsUi();
    alertAndLogError(error, "Failed to update memory settings");
  }
}

async function setSearchAgentEnabled(enabled) {
  if (!selectors.searchToolToggle) return;
  const desired = !!enabled;
  const previous = state.searchAgentEnabled;
  state.searchAgentEnabled = desired;
  updateSearchAgentToggleUi();
  if (!state.conversationId) {
    state.pendingSearchAgentEnabled = desired;
    logEvent(`Search agent ${desired ? "will be enabled" : "will be disabled"} once the next reply is sent.`);
    return;
  }
  try {
    const response = await apiRequest(`/conversations/${state.conversationId}/search-agent`, {
      method: "POST",
      body: JSON.stringify({ enabled: desired }),
    });
    state.searchAgentEnabled = !!response.search_agent_enabled;
    state.pendingSearchAgentEnabled = null;
    updateSearchAgentToggleUi();
    logEvent(`Search agent ${state.searchAgentEnabled ? "enabled" : "disabled"}.`);
  } catch (error) {
    state.searchAgentEnabled = previous;
    updateSearchAgentToggleUi();
    alertAndLogError(error, "Failed to update search agent availability");
  }
}

export function appendLocalMessage(role, content) {
  const message = {
    role,
    content,
    created_at: new Date().toISOString(),
    metadata: {},
  };
  const existing = Array.isArray(state.currentMessages) ? state.currentMessages.slice() : [];
  existing.push(message);
  renderMessages(existing);
}

// Backward compatibility: some flows/logs referenced appendMessageToLog; keep a safe alias.
export function appendMessageToLog(message) {
  if (!message) return;
  appendLocalMessage(message.role || "user", message.content || "");
}

export async function sendChatMessage(message) {
  if (state.loading) {
    return false;
  }
  const trimmed = (message || "").trim();
  if (!trimmed) {
    return false;
  }
  if (!state.conversationId && !state.selectedProjectId) {
    alert("Create or select a project before starting a conversation.");
    return false;
  }
  const preview = getLogSnippet(trimmed);
  logEvent(`Submitting message${preview ? `: \"${preview}\"` : ""}`);
  state.loading = true;
  setChatThinking(true);
  try {
    const body = {
      conversation_id: state.conversationId,
      message: trimmed,
      search_agent_enabled: state.searchAgentEnabled,
      memory_scope: state.memoryScope,
      automatic_memory_read: state.automaticMemoryRead,
      memory_write_enabled: state.memoryWriteEnabled,
      canvas_markdown: state.canvasMarkdown,
      canvas_enabled: state.canvasEnabled,
      canvas_ai_edit_enabled: state.canvasEnabled && state.canvasAiEditEnabled,
      provider: state.conversationProvider || state.chatProvider || "auto",
    };
    const pendingConversationProvider = state.conversationId ? "" : state.conversationProvider;
    const speechPrompt = getSpeechSystemPromptForRequest();
    if (speechPrompt) {
      body.speech_system_prompt = speechPrompt;
    }
    if (state.editingContext && state.editingContext.conversationId === state.conversationId) {
      if (state.editingContext.messageId) {
        body.edit_message_id = state.editingContext.messageId;
      } else {
        body.edit_from_index = state.editingContext.messageIndex;
      }
    }
    if (!state.conversationId && state.selectedProjectId) {
      body.project_id = state.selectedProjectId;
    }
    const payload = await apiRequest("/chat", {
      method: "POST",
      body: JSON.stringify(body),
    });
    state.conversationId = payload.conversation_id;
    state.conversationProjectId = payload.project_id;
    applyConversationFavorite(payload);
    state.searchAgentEnabled = !!payload.search_agent_enabled;
    state.pendingSearchAgentEnabled = null;
    updateSearchAgentToggleUi();
    applyConversationMemorySettings(payload);
    state.conversationProvider = payload.provider || pendingConversationProvider || "";
    if (pendingConversationProvider && !payload.provider) {
      try {
        await apiRequest(`/conversations/${payload.conversation_id}/provider`, {
          method: "POST",
          body: JSON.stringify({ provider: pendingConversationProvider }),
        });
      } catch (error) {
        logError("Failed to save chat provider", error);
      }
    }
    reloadAdvisorsForActiveProject();
    clearEditingContext();
    if (state.selectedProjectId !== payload.project_id) {
      state.selectedProjectId = payload.project_id;
      updateSelectedProjectLabel();
    }
    renderMessages(payload.messages, { scrollTargetRole: "user" });
    selectors.title.textContent = payload.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(payload.updated_at).toLocaleString()}`;
    updateConversationProjectLabel();
    applyCanvasFromChatResponse(payload);
    maybeSpeakAssistantReply(payload.reply, state.overlayVisible);
    notifyAdvisorsOfNewMessages(payload.messages);
    await loadConversations();
    updateUrl({ project: payload.project_id || state.selectedProjectId, chat: payload.conversation_id });
    logEvent(`Assistant response received${payload.title ? ` for \"${payload.title}\"` : ""}`, "success");
    logTokenUsage(payload);
    return true;
  } catch (error) {
    alertAndLogError(error, "Chat request failed");
    return false;
  } finally {
    state.loading = false;
    setChatThinking(false);
  }
}

/** Logs the OpenAI token counts from a chat response into the activity log. */
function logTokenUsage(payload) {
  const usage = payload.usage;
  if (!usage || (usage.prompt_tokens == null && usage.completion_tokens == null && usage.total_tokens == null)) {
    return;
  }
  const parts = [];
  if (usage.prompt_tokens != null) {
    parts.push(`${usage.prompt_tokens} prompt`);
  }
  if (usage.completion_tokens != null) {
    parts.push(`${usage.completion_tokens} completion`);
  }
  if (usage.total_tokens != null) {
    parts.push(`${usage.total_tokens} total`);
  }
  logEvent(`Token usage: ${parts.join(", ")}`, "info");
}

export function clearEditingContext() {
  state.editingContext = null;
  if (selectors.editNotice) {
    selectors.editNotice.classList.add("d-none");
  }
  autoResizeMessageInput();
}

// Grows the chat textarea to fit its content plus ~2 lines, capped at 75% of the
// viewport height. Runs on input and after loading content into the field (editing).
function autoResizeMessageInput() {
  const el = selectors.messageInput;
  if (!el) return;
  el.style.height = "auto";
  const lineHeight = parseFloat(getComputedStyle(el).lineHeight) || 24;
  const target = el.scrollHeight + 2 * lineHeight;
  const max = Math.floor(window.innerHeight * 0.75);
  el.style.height = `${Math.min(target, max)}px`;
  el.style.overflowY = target > max ? "auto" : "hidden";
}

function updateEditNotice() {
  if (!selectors.editNotice || !selectors.editNoticeText) {
    return;
  }
  const context = state.editingContext;
  if (!context || context.conversationId !== state.conversationId) {
    selectors.editNotice.classList.add("d-none");
    return;
  }
  const target = context.messageId
    ? state.currentMessages.find((msg) => msg.id === context.messageId)
    : state.currentMessages[context.messageIndex];
  if (!target || (target.role !== "user" && target.role !== "assistant")) {
    clearEditingContext();
    return;
  }
  const timestamp = target.created_at ? new Date(target.created_at).toLocaleString() : "previous message";
  selectors.editNoticeText.textContent =
    `Editing ${target.role === "assistant" ? "assistant " : ""}message from ${timestamp}. Submit to create a new branch.`;
  selectors.editNotice.classList.remove("d-none");
}

// Returns true when the edit context was set up (message loaded into the chat input).
function beginEditingMessage(messageIndex) {
  if (!state.conversationId) return false;
  const target = state.currentMessages[messageIndex];
  if (!target || (target.role !== "user" && target.role !== "assistant")) return false;
  state.editingContext = {
    conversationId: state.conversationId,
    messageIndex,
    messageId: target.id,
    createdAt: target.created_at,
  };
  selectors.messageInput.value = target.content;
  selectors.messageInput.focus();
  autoResizeMessageInput();
  try {
    const end = target.content.length;
    selectors.messageInput.setSelectionRange(end, end);
  } catch (_) {
    // selection can fail on some mobile keyboards; ignore
  }
  updateEditNotice();
  return true;
}

// Per-message "⤢" button: loads the message into the chat input for editing and opens it maximized.
function createMessageMaximizeButton(messageIndex) {
  const button = document.createElement("button");
  button.type = "button";
  button.className = "btn btn-link btn-sm p-0 ms-2 maximize-message-btn";
  button.textContent = "⤢";
  button.title = "Maximize this message";
  button.setAttribute("aria-label", "Maximize this message");
  button.addEventListener("click", () => {
    if (beginEditingMessage(messageIndex)) {
      maximizedMessageText = selectors.messageInput.value;
      openMessageInputMaximize?.();
    }
  });
  return button;
}

async function copyMessageToClipboard(text, button) {
  if (!text) return;
  let copied = false;
  if (navigator.clipboard && typeof navigator.clipboard.writeText === "function") {
    try {
      await navigator.clipboard.writeText(text);
      copied = true;
    } catch (_) {
      copied = false;
    }
  }
  if (!copied) {
    try {
      const textarea = document.createElement("textarea");
      textarea.value = text;
      textarea.setAttribute("readonly", "");
      textarea.style.position = "fixed";
      textarea.style.top = "-9999px";
      textarea.style.opacity = "0";
      document.body.appendChild(textarea);
      textarea.select();
      copied = document.execCommand("copy");
      document.body.removeChild(textarea);
    } catch (_) {
      copied = false;
    }
  }
  if (button) {
    const originalTitle = button.title || "Copy to clipboard";
    button.title = copied ? "Copied!" : "Copy failed";
    const originalHTML = button.innerHTML;
    button.classList.add(copied ? "copied" : "copy-failed");
    button.innerHTML = copied ? "&#10003;" : "&#10007;"; // ✓ / ✗
    window.setTimeout(() => {
      button.classList.remove("copied", "copy-failed");
      button.innerHTML = originalHTML;
      button.title = originalTitle;
    }, 1200);
  }
}

async function selectMessageVersion(messageId) {
  if (!state.conversationId || !messageId) return;
  const previousMessageScroll = selectors.messageList ? selectors.messageList.scrollTop : 0;
  try {
    const payload = await apiRequest(`/conversations/${state.conversationId}/select-message`, {
      method: "POST",
      body: JSON.stringify({ message_id: messageId }),
    });
    state.searchAgentEnabled = !!payload.search_agent_enabled;
    state.pendingSearchAgentEnabled = null;
    updateSearchAgentToggleUi();
    applyConversationMemorySettings(payload);
    applyConversationFavorite(payload);
    clearEditingContext();
    renderMessages(payload.messages);
    selectors.title.textContent = payload.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(payload.updated_at).toLocaleString()}`;
    updateConversationProjectLabel();
    await loadConversations();
    restoreMessageScroll(previousMessageScroll);
  } catch (error) {
    alertAndLogError(error, "Failed to switch message version");
  }
}

function restoreMessageScroll(scrollTop) {
  const container = selectors.messageList;
  if (!container) return;
  const clampScroll = () => {
    const maxScroll = Math.max(0, container.scrollHeight - container.clientHeight);
    container.scrollTop = Math.min(scrollTop, maxScroll);
  };
  window.requestAnimationFrame(() => {
    clampScroll();
    window.setTimeout(clampScroll, 0);
  });
}

function getMessageElements() {
  if (!selectors.messageList) {
    return [];
  }
  return Array.from(selectors.messageList.querySelectorAll(".chat-message"));
}

function getMessageOffsetTop(container, message) {
  if (!container || !message) {
    return 0;
  }
  return message.offsetTop - container.offsetTop;
}

// Matches the @media (max-width: 991.98px) CSS breakpoint. In the stacked layout
// the chat log is NOT the scroll container: it grows to its full content height
// while the page (window) scrolls instead, so `messageList.scrollTo()` is a no-op
// and the jump buttons would light up but move nothing. In that mode we must
// scroll the window.
function isStackedLayout() {
  return window.innerWidth <= 991.98;
}

function getScroller() {
  if (isStackedLayout()) {
    return document.scrollingElement || document.documentElement;
  }
  return selectors.messageList;
}

function getScrollTop() {
  const scroller = getScroller();
  return scroller ? scroller.scrollTop : 0;
}

function messageScrollTop(message) {
  // Position of a message in the coordinate space the scroller uses: for the
  // message list this is its offset within the list; for the window scroller
  // this is its absolute position in the document.
  if (!message) {
    return 0;
  }
  if (isStackedLayout()) {
    return message.getBoundingClientRect().top + getScrollTop();
  }
  return getMessageOffsetTop(selectors.messageList, message);
}

function scrollTo(scrollTop, behavior = "smooth") {
  const scroller = getScroller();
  if (!scroller) {
    return;
  }
  let clamped = scrollTop;
  if (isStackedLayout()) {
    const doc = document.scrollingElement || document.documentElement;
    clamped = Math.min(Math.max(scrollTop, 0), Math.max(0, doc.scrollHeight - window.innerHeight));
  } else {
    clamped = clampContainerScroll(scroller, scrollTop);
  }
  if (scroller.scrollTo) {
    scroller.scrollTo({ top: clamped, behavior });
  } else {
    scroller.scrollTop = clamped;
  }
}

function clampContainerScroll(container, scrollTop) {
  if (!container) {
    return 0;
  }
  const maxScroll = Math.max(0, container.scrollHeight - container.clientHeight);
  return Math.min(Math.max(scrollTop, 0), maxScroll);
}

// On reload the sidebar is scrolled to wherever it last was, so the active
// project/chat may be off-screen. `block: "nearest"` nudges only the sidebar
// scroller (not the whole page) just enough to reveal the active row.
function revealActiveSidebarItem() {
  const projectActive = selectors.projectList?.querySelector(".active");
  projectActive?.scrollIntoView({ block: "nearest" });
  const chatActive = selectors.conversationList?.querySelector(".active");
  chatActive?.scrollIntoView({ block: "nearest" });
}

function findTopVisibleMessageIndex(container, messages, threshold = 8) {
  if (!container || !messages.length) {
    return -1;
  }
  const currentTop = getScrollTop();
  let firstVisibleIndex = messages.length - 1;
  for (let index = 0; index < messages.length; index += 1) {
    const messageTop = messageScrollTop(messages[index]);
    const messageBottom = messageTop + messages[index].offsetHeight;
    if (messageBottom > currentTop + threshold) {
      firstVisibleIndex = index;
      break;
    }
  }

  const firstVisibleTop = messageScrollTop(messages[firstVisibleIndex]);
  if (Math.abs(firstVisibleTop - currentTop) <= threshold) {
    return firstVisibleIndex;
  }
  return Math.max(0, firstVisibleIndex - 1);
}

function scrollToMessage(target, behavior = "smooth") {
  if (!target) {
    return;
  }
  scrollTo(messageScrollTop(target), behavior);
}

/**
 * Scrolls the chat log to the message with the given id (and optionally flashes a
 * highlight) so it can be found visually. Used by search-result deep links
 * (e.g. /project/<id>/chat/<id>#message-<messageId>) and same-tab search clicks.
 *
 * @param {string|number} messageId message to locate
 * @param {object} options
 * @param {boolean} [options.highlight] flash the message background
 * @param {string} [options.highlightTerm] also wrap every occurrence of this term
 *   in the message body in a <mark>, marking the found text (the T in
 *   `#message-<id>:~:text=<term>`).
 */
export function scrollToMessageById(messageId, { highlight = false, highlightTerm = null } = {}) {
  if (messageId == null || !selectors.messageList) {
    return;
  }
  const target = selectors.messageList.querySelector(
    `.chat-message#message-${CSS.escape(String(messageId))}`
  );
  if (!target) {
    return;
  }
  scrollToMessage(target, "auto");
  if (highlightTerm) {
    markFoundText(target, highlightTerm);
  }
  if (highlight) {
    target.classList.remove("message-highlight");
    // Force a reflow so a repeated click on the same result restarts the animation.
    void target.offsetWidth;
    target.classList.add("message-highlight");
  }
}

// Wraps occurrences of `term` in the message body's text in <mark> so the found
// text is visually marked. Operates on the rendered body, skips code blocks, and
// clips very long terms to avoid pathological work.
function markFoundText(messageEl, term) {
  const body = messageEl.querySelector(".mt-1");
  if (!body) {
    return;
  }
  const needle = (term || "").trim().toLowerCase();
  if (!needle || needle.length > 200) {
    return;
  }
  const ESCAPED = new Set(["PRE", "CODE", "SCRIPT", "STYLE", "MARK"]);
  const walker = document.createTreeWalker(body, NodeFilter.SHOW_TEXT, {
    acceptNode(node) {
      if (node.nodeValue == null || !node.nodeValue.toLowerCase().includes(needle)) {
        return NodeFilter.FILTER_REJECT;
      }
      const parent = node.parentElement;
      if (parent && ESCAPED.has(parent.tagName)) {
        return NodeFilter.FILTER_REJECT;
      }
      return NodeFilter.FILTER_ACCEPT;
    },
  });
  const nodes = [];
  while (walker.nextNode()) {
    nodes.push(walker.currentNode);
  }
  for (const textNode of nodes) {
    const parent = textNode.parentNode;
    const text = textNode.nodeValue;
    const frag = document.createDocumentFragment();
    let start = 0;
    let index;
    while ((index = text.toLowerCase().indexOf(needle, start)) !== -1) {
      if (index > start) {
        frag.appendChild(document.createTextNode(text.slice(start, index)));
      }
      const mark = document.createElement("mark");
      mark.className = "search-text-highlight";
      mark.textContent = text.slice(index, index + needle.length);
      frag.appendChild(mark);
      start = index + needle.length;
    }
    if (start < text.length) {
      frag.appendChild(document.createTextNode(text.slice(start)));
    }
    parent.replaceChild(frag, textNode);
  }
}

// ---------------------------------------------------------------------------
// Read-aloud ("Vorlesen"): reads an assistant message aloud sentence by sentence
// via the browser's speechSynthesis and highlights the sentence currently being
// spoken in yellow, scrolling the message into view. The button and highlight
// live inside the message wrapper, which also carries the #message-<id> anchor
// used by global search, so scrolling/highlighting here reuses that same anchor.
// ---------------------------------------------------------------------------

function readAloudLang() {
  const configured = (state.voiceLanguage || "").trim();
  if (configured) return configured;
  return (typeof navigator !== "undefined" && navigator.language) || "en";
}

function readAloudVoice() {
  if (typeof speechSynthesis === "undefined") return null;
  try {
    const voices = speechSynthesis.getVoices() || [];
    const selected = (state.voiceSelect || "").trim();
    if (selected) {
      const explicit = voices.find((v) => v.name === selected);
      if (explicit) return explicit;
    }
    const lang = readAloudLang().toLowerCase();
    return (
      voices.find((v) => v.lang && v.lang.toLowerCase() === lang) ||
      voices.find((v) => v.lang && v.lang.toLowerCase().startsWith(lang)) ||
      null
    );
  } catch {
    return null;
  }
}

function getReadAloudMessageEl() {
  if (readAloud.messageId == null || !readAloud.target) return null;
  return readAloud.target.getRoot();
}

function messageReadAloudTarget(messageId) {
  const getRoot = () =>
    selectors.messageList?.querySelector(
      `.chat-message#message-${CSS.escape(String(messageId))}`
    ) || null;
  return {
    getRoot,
    getBody: () => getRoot()?.querySelector(".mt-1") || null,
    scroll: () => {
      const root = getRoot();
      if (root) scrollToMessage(root, "smooth");
    },
  };
}

function clearReadAloudHighlight() {
  for (const mark of readAloud.sentenceMarks) {
    const parent = mark.parentNode;
    if (!parent) continue;
    // Unwrap the <mark> back into a plain text node.
    parent.replaceChild(document.createTextNode(mark.textContent), mark);
    parent.normalize();
  }
  readAloud.sentenceMarks = [];
  const el = getReadAloudMessageEl();
  if (el) {
    el.classList.remove("read-aloud-reading");
  }
  readAloud.wrapperReading = false;
}

// Wraps the first occurrence of `needle` in the message body's text nodes in a
// yellow <mark>, skipping code blocks. Returns true if a match was made.
function wrapReadAloudText(body, needle) {
  if (!body || !needle) return false;
  const ESCAPED = new Set(["PRE", "CODE", "SCRIPT", "STYLE", "MARK"]);
  const walker = document.createTreeWalker(body, NodeFilter.SHOW_TEXT, {
    acceptNode(node) {
      if (node.nodeValue == null || !node.nodeValue.includes(needle)) {
        return NodeFilter.FILTER_REJECT;
      }
      const parent = node.parentElement;
      if (parent && ESCAPED.has(parent.tagName)) return NodeFilter.FILTER_REJECT;
      return NodeFilter.FILTER_ACCEPT;
    },
  });
  let node;
  while ((node = walker.nextNode())) {
    const text = node.nodeValue;
    const index = text.indexOf(needle);
    if (index === -1) continue;
    const frag = document.createDocumentFragment();
    if (index > 0) frag.appendChild(document.createTextNode(text.slice(0, index)));
    const mark = document.createElement("mark");
    mark.className = "read-aloud-highlight";
    mark.textContent = needle;
    frag.appendChild(mark);
    readAloud.sentenceMarks.push(mark);
    if (index + needle.length < text.length) {
      frag.appendChild(document.createTextNode(text.slice(index + needle.length)));
    }
    node.parentNode.replaceChild(frag, node);
    return true;
  }
  return false;
}

// Highlights the currently spoken sentence and scrolls the message into view.
// Falls back to a whole-body yellow highlight when the sentence cannot be matched
// exactly in the rendered markdown (e.g. it spans formatting or a code block).
function highlightReadAloudSentence(sentence) {
  const el = getReadAloudMessageEl();
  if (!el) return;
  clearReadAloudHighlight();
  const needle = (sentence || "").trim();
  if (!needle) return;
  const body = readAloud.target.getBody();
  if (!wrapReadAloudText(body, needle)) {
    el.classList.add("read-aloud-reading");
    readAloud.wrapperReading = true;
    readAloud.target.scroll(null);
  } else {
    readAloud.target.scroll(readAloud.sentenceMarks[0] || null);
  }
}

function resetReadAloudButton() {
  const btn = readAloud.button;
  readAloud.button = null;
  if (!btn) return;
  btn.innerHTML = "&#128266;";
  btn.title = "Vorlesen";
  btn.classList.remove("reading");
}

function stopReadAloud() {
  readAloud.sessionId = null;
  readAloud.index = -1;
  resetReadAloudButton();
  // Clear the highlight while messageId is still set, so the message element can
  // still be found (getReadAloudMessageEl() needs a non-null messageId).
  clearReadAloudHighlight();
  readAloud.messageId = null;
  readAloud.target = null;
  readAloud.segments = [];
  readAloud.startFrom = null;
  if (typeof speechSynthesis !== "undefined") {
    speechSynthesis.cancel();
  }
}

// Strips markdown/inline markup from a single line so the read-aloud speaks the
// visible words and not the syntax (*, **, #, `, >, [..](url), <br>, ...).
// Heading markers (#) are intentionally NOT stripped here: they are detected by the
// caller and become their own spoken unit with a pause around them.
function stripInlineMarkdown(line) {
  return String(line || "")
    .replace(/!\[([^\]]*)\]\([^)]*\)/g, "$1") // ![alt](url) -> alt
    .replace(/\[([^\]]*)\]\([^)]*\)/g, "$1") // [label](url) -> label
    .replace(/`([^`]*)`/g, "$1") // inline code -> content
    .replace(/^\s*[-*+]\s+/, "") // unordered list marker
    .replace(/^\s*\d+[.)]\s+/, "") // ordered list marker
    .replace(/^\s*>\s?/, "") // blockquote marker
    .replace(/(\*\*|__)(.*?)\1/g, "$2") // bold
    .replace(/(\*|_)(.*?)\1/g, "$2") // emphasis
    .replace(/<br\s*\/?>/gi, " ") // <br> -> space (pause handled separately)
    .trim();
}

// Turns a markdown table row (e.g. "| a | b |") into readable text, dropping the pipe
// separator syntax. Returns "" for the separator row (|----|----|) so it is skipped.
function stripTableRow(line) {
  const cells = String(line)
    .split("|")
    .map((cell) => stripInlineMarkdown(cell))
    .filter((cell) => cell.length > 0);
  if (!cells.length) return "";
  // The alignment/separator row (only dashes/colons) holds no content to read.
  if (cells.every((cell) => /^[-: ]+$/.test(cell))) return "";
  return cells.join(" ");
}

// Splits raw markdown message content into speakable units. Body text is split into
// sentences (each spoken as its own utterance, so it can be highlighted in turn).
// Headings become their own unit with a short pause before and after, markdown tables
// are read as plain text without pipe syntax, and a <br> splits its line into separate
// units with a small pause - so the read-aloud reads the words, not the markup.
function segmentForReadAloud(text) {
  const segments = [];
  const rawLines = String(text || "").replace(/\r\n/g, "\n").split("\n");
  rawLines.forEach((rawLine) => {
    const isHeading = /^\s*#{1,6}\s+/.test(rawLine);
    // A <br> inside a line breaks it into units; each side is spoken with a small
    // pause between them (instead of saying "<br>").
    const parts = String(rawLine).split(/<br\s*\/?>/gi);
    parts.forEach((part, partIndex) => {
      let clean;
      if (!isHeading && /\|/.test(part)) {
        // Markdown table row: read the cells as plain text, skip separator rows.
        clean = stripTableRow(part).trim();
      } else {
        clean = stripInlineMarkdown(part);
        if (isHeading) clean = clean.replace(/^\s*#{1,6}\s+/, "").trim();
      }
      if (!clean) return;
      const units = isHeading ? [clean] : splitTextIntoSentences(clean);
      units.forEach((unit, unitIndex) => {
        const firstUnit = partIndex === 0 && unitIndex === 0;
        segments.push({
          text: unit,
          isHeading,
          pauseBefore: firstUnit && isHeading ? 280 : 0,
          pauseAfter: partIndex < parts.length - 1 ? 200 : isHeading ? 160 : 0,
        });
      });
    });
  });
  return segments;
}

export function startReadAloud(messageId, text, button = null, target = null) {
  if (typeof speechSynthesis === "undefined") {
    logEvent("Read-aloud: Web Speech is not supported in this browser", "info");
    return;
  }
  stopReadAloud();
  const trimmed = (text || "").trim();
  if (!trimmed) return;
  const segments = segmentForReadAloud(trimmed);
  if (!segments.length) return;

  readAloud.messageId = messageId;
  readAloud.target = target || messageReadAloudTarget(messageId);
  readAloud.segments = segments;
  readAloud.sessionId = String(Date.now());
  const sessionId = readAloud.sessionId;
  readAloud.button = button;
  if (button) {
    button.innerHTML = "&#9209;"; // ⏹
    button.title = "Stop reading";
    button.classList.add("reading");
  }

  const speakIndex = (index) => {
    if (readAloud.sessionId !== sessionId) return;
    if (readAloud.startFrom != null) {
      index = readAloud.startFrom;
      readAloud.startFrom = null;
    }
    if (index >= segments.length) {
      stopReadAloud();
      return;
    }
    const segment = segments[index] || {};
    const text = (segment.text || "").trim();
    if (!text) {
      speakIndex(index + 1);
      return;
    }
    const advance = () => {
      if (readAloud.sessionId !== sessionId) return;
      readAloud.index = index;
      highlightReadAloudSentence(text);
      const token = (readAloud.utteranceToken = (readAloud.utteranceToken || 0) + 1);
      const utteranceStale = () => token !== readAloud.utteranceToken;
      const utterance = new SpeechSynthesisUtterance(text);
      utterance.lang = readAloudLang();
      const voice = readAloudVoice();
      if (voice) utterance.voice = voice;
      utterance.rate = 1;
      utterance.pitch = 1;
      const next = () => {
        if (readAloud.sessionId !== sessionId || utteranceStale()) return;
        // A short timed pause after this segment (a heading or a <br>) gives a natural
        // break; the session guard makes a stale timer harmless after a stop.
        const pauseAfter = segment.pauseAfter || 0;
        if (pauseAfter) {
          setTimeout(() => speakIndex(index + 1), pauseAfter);
        } else {
          speakIndex(index + 1);
        }
      };
      utterance.addEventListener("end", next, { once: true });
      utterance.addEventListener("error", next, { once: true });
      speechSynthesis.cancel();
      speechSynthesis.speak(utterance);
    };
    // pause before a heading so it stands apart from the preceding body text.
    const pauseBefore = segment.pauseBefore || 0;
    if (pauseBefore) {
      setTimeout(advance, pauseBefore);
    } else {
      advance();
    }
  };
  speakIndex(0);
}

export function toggleReadAloud(button, messageId, text, target = null) {
  if (readAloud.sessionId != null && readAloud.messageId === messageId) {
    stopReadAloud();
    return;
  }
  startReadAloud(messageId, text, button, target);
}

// Click-to-continue: a click into the text of the message being read jumps the
// reading to the sentence at the click position (ignored while selecting text or
// when clicking links/buttons).
export function continueReadAloudFromClick(event, messageId, bodyEl) {
  if (readAloud.sessionId == null || readAloud.messageId !== messageId) return;
  if (!bodyEl || event.target?.closest?.("a, button, input, textarea")) return;
  const selection = window.getSelection?.();
  if (selection && !selection.isCollapsed) return;
  let node = null;
  let offset = 0;
  if (document.caretPositionFromPoint) {
    const pos = document.caretPositionFromPoint(event.clientX, event.clientY);
    if (pos) ({ offsetNode: node, offset } = pos);
  } else if (document.caretRangeFromPoint) {
    const range = document.caretRangeFromPoint(event.clientX, event.clientY);
    if (range) ({ startContainer: node, startOffset: offset } = range);
  }
  if (!node || !bodyEl.contains(node)) return;
  const pre = document.createRange();
  pre.selectNodeContents(bodyEl);
  pre.setEnd(node, offset);
  const clickPos = pre.toString().length;
  const full = bodyEl.textContent || "";
  // Locate each segment in the rendered text (in order); the target is the last
  // segment starting at or before the click.
  let cursor = 0;
  let target = 0;
  readAloud.segments.forEach((segment, i) => {
    const text = (segment.text || "").trim();
    if (!text) return;
    const at = full.indexOf(text, cursor);
    if (at === -1) return;
    cursor = at + text.length;
    if (at <= clickPos) target = i;
  });
  readAloud.startFrom = target;
  // Cancelling fires the current utterance's end/error, which then picks up startFrom.
  speechSynthesis.cancel();
}

// Scrolls to (and highlights) the message referenced by a #message-<id> URL
// fragment, applied after a conversation finishes opening (e.g. new-tab load).
// Supports an optional text-fragment directive, #message-<id>:~:text=<term>,
// so the found text is marked in addition to the message being located.
function scrollToMessageFromHash() {
  const match = window.location.hash.match(/^#message-([^/:]+)(?::~:text=([^:]*))?$/);
  if (!match) {
    return;
  }
  let messageId;
  let highlightTerm = null;
  try {
    messageId = decodeURIComponent(match[1]);
    if (match[2]) {
      highlightTerm = decodeURIComponent(match[2]);
    }
  } catch (error) {
    return;
  }
  scrollToMessageById(messageId, { highlight: true, highlightTerm });
}

// Document-space top of an element in the stacked (window-scroller) layout.
function stackedElementTop(elem) {
  if (!elem) {
    return null;
  }
  return elem.getBoundingClientRect().top + getScrollTop();
}

// The "current message" in view: the topmost message at the top edge of the
// chat, so one "go to top" aligns the conversation the user is reading.
function currentChatAnchorTop() {
  const messages = getMessageElements();
  if (!messages.length) {
    return null;
  }
  const index = findTopVisibleMessageIndex(selectors.messageList, messages);
  return stackedElementTop(messages[Math.max(0, index)]);
}

function firstUserMessageTop() {
  const first = selectors.messageList?.querySelector(".chat-message.user");
  return first ? stackedElementTop(first) : null;
}

// "Go to top" moves the view upward in steps: in the stacked layout the page
// scrolls, so each press lands on the next region up — current chat message,
// then the first user message, then the canvas (if shown), then the very top.
// In the desktop layout the message list is its own scroller, so it jumps
// straight to the top of the conversation.
export function jumpToTop() {
  if (!isStackedLayout()) {
    scrollTo(0);
    return;
  }
  const current = getScrollTop();
  // Anchors from deepest (largest scroll) to topmost (0). Only include regions
  // that exist / are shown.
  const anchors = [];
  const chat = currentChatAnchorTop();
  if (chat != null) {
    anchors.push(chat);
  }
  const firstUser = firstUserMessageTop();
  if (firstUser != null) {
    anchors.push(firstUser);
  }
  if (state.canvasEnabled) {
    const canvas = stackedElementTop(selectors.canvasEditor);
    if (canvas != null) {
      anchors.push(canvas);
    }
  }
  anchors.push(0);
  // Step up: pick the deepest (first) anchor that is above the current scroll
  // position, so each press lands on the next region up instead of jumping
  // straight to the top.
  let next = 0;
  for (const a of anchors) {
    if (a < current - 1) {
      next = a;
      break;
    }
  }
  scrollTo(next);
}

export function jumpToBottom() {
  const scroller = getScroller();
  if (!scroller) {
    return;
  }
  scrollTo(scroller.scrollHeight);
}

export function jumpToPreviousMessage() {
  const messages = getMessageElements();
  if (!messages.length) {
    return;
  }
  const activeIndex = findTopVisibleMessageIndex(selectors.messageList, messages);
  if (activeIndex < 0) {
    return;
  }
  scrollToMessage(messages[Math.max(0, activeIndex - 1)]);
}

export function jumpToNextMessage() {
  if (isStackedLayout() && stepDownStacked()) {
    return;
  }
  const messages = getMessageElements();
  if (!messages.length) {
    return;
  }
  const activeIndex = findTopVisibleMessageIndex(selectors.messageList, messages);
  if (activeIndex < 0) {
    return;
  }
  scrollToMessage(messages[Math.min(messages.length - 1, activeIndex + 1)]);
}

// In the stacked layout the regions are laid out top-to-bottom as canvas (if
// shown), then first user message, then the message list. This mirrors the
// up-button: starting at the top each press lands on the next region down —
// canvas first, then first user message — returning true once a region anchor
// was hit, and false once the view is inside the message list so the caller
// falls back to message-by-message navigation.
function stepDownStacked() {
  const current = getScrollTop();
  const anchors = [];
  if (state.canvasEnabled) {
    const canvas = stackedElementTop(selectors.canvasEditor);
    if (canvas != null) {
      anchors.push(canvas);
    }
  }
  const firstUser = firstUserMessageTop();
  if (firstUser != null) {
    anchors.push(firstUser);
  }
  // Step down: pick the shallowest anchor that is below the current position.
  for (const anchor of anchors) {
    if (anchor > current + 1) {
      scrollTo(anchor);
      return true;
    }
  }
  return false;
}

export function renderMessages(messages = [], options = {}) {

  // A conversation re-render removes the read-aloud DOM (message wrappers) and the
  // current message may no longer be visible; stop any active read-aloud playback.
  stopReadAloud();

  showConversationView();
  const { preserveScroll = false, scrollTargetRole = null, scrollToStart = false } = options || {};
  const container = selectors.messageList;
  const previousScrollTop = preserveScroll ? container.scrollTop : 0;
  selectors.messageList.innerHTML = "";
  state.currentMessages = Array.isArray(messages) ? messages.slice() : [];
  if (state.editingContext && state.editingContext.conversationId !== state.conversationId) {
    clearEditingContext();
  }
  if (!messages.length) {
    selectors.messageList.innerHTML = '<div class=\"text-muted\">No messages yet.</div>';
    clearEditingContext();
    return;
  }
  messages.forEach((msg, index) => {
    const wrapper = document.createElement("div");
    wrapper.className = `chat-message ${msg.role}`;
    // Anchor target so a search result can deep-link to / scroll to this message.
    if (msg.id != null) {
      wrapper.id = `message-${msg.id}`;
    }
    const timestamp = escapeHtml(new Date(msg.created_at).toLocaleString());
    const header = document.createElement("div");
    header.className = "chat-message-header";
    const roleLabel = document.createElement("div");
    roleLabel.className = "fw-semibold text-capitalize";
    roleLabel.textContent = msg.role;
    const meta = document.createElement("div");
    meta.className = "chat-message-meta";
    if (msg.role === "assistant") {
      const metadata = msg.metadata || {};
      const searchRuns = Array.isArray(metadata.search_tool_runs) ? metadata.search_tool_runs : [];
      if (searchRuns.length) {
        const actions = document.createElement("div");
        actions.className = "search-tool-actions inline-actions";
        searchRuns.forEach((run) => {
          const button = document.createElement("button");
          button.type = "button";
          button.className = "btn btn-outline-secondary btn-xs";
          button.textContent = "Search agent result";
          button.addEventListener("click", () => {
            showSearchAgentResult(run.search_task || run.question, run.answer);
          });
          actions.appendChild(button);
        });
        meta.appendChild(actions);
      }
    }
    const timeEl = document.createElement("time");
    timeEl.textContent = timestamp;
    meta.appendChild(timeEl);
    if (msg.role === "user") {
      if (Number.isInteger(msg.branch_count) && msg.branch_count > 1) {
        const switcher = document.createElement("div");
        switcher.className = "message-version-switcher";
        const prevBtn = document.createElement("button");
        prevBtn.type = "button";
        prevBtn.className = "btn btn-link btn-xs p-0 message-version-btn";
        prevBtn.innerHTML = "&lsaquo;";
        prevBtn.title = "Previous version";
        prevBtn.disabled = !msg.branch_prev_id;
        prevBtn.addEventListener("click", () => selectMessageVersion(msg.branch_prev_id));
        const label = document.createElement("span");
        label.className = "message-version-label";
        const index = msg.branch_index || 1;
        label.textContent = `v${index}/${msg.branch_count}`;
        const nextBtn = document.createElement("button");
        nextBtn.type = "button";
        nextBtn.className = "btn btn-link btn-xs p-0 message-version-btn";
        nextBtn.innerHTML = "&rsaquo;";
        nextBtn.title = "Next version";
        nextBtn.disabled = !msg.branch_next_id;
        nextBtn.addEventListener("click", () => selectMessageVersion(msg.branch_next_id));
        switcher.appendChild(prevBtn);
        switcher.appendChild(label);
        switcher.appendChild(nextBtn);
        meta.appendChild(switcher);
      }
      const editBtn = document.createElement("button");
      editBtn.type = "button";
      editBtn.className = "btn btn-link btn-sm p-0 ms-2 edit-message-btn";
      editBtn.innerHTML = "&#9998;";
      editBtn.title = "Edit this message";
      editBtn.addEventListener("click", () => beginEditingMessage(index));
      meta.appendChild(editBtn);
    }
    header.appendChild(roleLabel);
    header.appendChild(meta);

    const body = document.createElement("div");
    body.className = "mt-1";
    // If the message content is wrapped in triple-backtick fences (optionally with "markdown"),
    // remove those fences so the inner markdown renders correctly.
    let content = msg.content || "";
    // Normalize CRLF -> LF
    content = content.replace(/\r\n/g, "\n");
    // Convert escaped literal backslash-n sequences into real newlines (server sometimes sends "\\n")
    content = content.replace(/\\n/g, "\n");
    // If the assistant accidentally concatenated a section separator and a heading on the same line like
    // "--- ## Heading" turn that into a proper newline so the heading is recognized by markdown parsers.
    content = content.replace(/---\s*##/g, "\n\n##");
    // Optional debug: set window.DEBUG_CHAT_RENDERING = true in browser console to see raw content
    if (window.DEBUG_CHAT_RENDERING) {
      console.debug("[chat.renderMessages] raw content:", content);
    }
    const fenceMatch = content.match(/^```(?:markdown)?\n([\s\S]*?)\n```$/i);
    if (fenceMatch) {
      content = fenceMatch[1];
    } else {
      // Also handle the case where the content starts with ``` and ends with ``` (no newline after fences)
      const altFenceMatch = content.match(/^```(?:markdown)?([\s\S]*?)```$/i);
      if (altFenceMatch) {
        content = altFenceMatch[1];
      }
    }

    if (msg.role === "assistant") {
      const copyBtn = document.createElement("button");
      copyBtn.type = "button";
      copyBtn.className = "btn btn-link btn-sm p-0 ms-2 copy-message-btn";
      copyBtn.innerHTML = "&#128203;";
      copyBtn.title = "Copy to clipboard";
      copyBtn.addEventListener("click", () => copyMessageToClipboard(content, copyBtn));
      meta.appendChild(copyBtn);
      const editBtn = document.createElement("button");
      editBtn.type = "button";
      editBtn.className = "btn btn-link btn-sm p-0 ms-2 edit-message-btn";
      editBtn.innerHTML = "&#9998;";
      editBtn.title = "Edit this message";
      editBtn.addEventListener("click", () => beginEditingMessage(index));
      meta.appendChild(editBtn);
    }

    meta.appendChild(createMessageMaximizeButton(index));

    // Read-aloud ("Vorlesen") button on both user and assistant messages.
    if (msg.role === "assistant" || msg.role === "user") {
      const readBtn = document.createElement("button");
      readBtn.type = "button";
      readBtn.className = "btn btn-link btn-sm p-0 ms-2 read-aloud-btn";
      readBtn.innerHTML = "&#128266;";
      readBtn.title = "Vorlesen";
      readBtn.addEventListener("click", () => toggleReadAloud(readBtn, msg.id, content));
      meta.appendChild(readBtn);
    }

    // Render Markdown (with a plain-text fallback) into the message body.
    body.innerHTML = markdownToSafeHtml(content);
    body.addEventListener("click", (event) =>
      continueReadAloudFromClick(event, msg.id, body)
    );
    // Assistant replies render as Markdown; double-click enters edit mode like the edit button.
    if (msg.role === "assistant") {
      body.addEventListener("dblclick", () => beginEditingMessage(index));
    }

    wrapper.appendChild(header);
    wrapper.appendChild(body);
    selectors.messageList.appendChild(wrapper);
  });
  updateEditNotice();

  // Scroll behavior: by default align the newest assistant message with the top
  // of the chat viewport. Specific flows can override that target role.
  try {
    if (preserveScroll) {
      container.scrollTop = clampContainerScroll(container, previousScrollTop);
      return;
    }
    const targetRole = scrollTargetRole || "assistant";
    const targetMessages = selectors.messageList.querySelectorAll(`.chat-message.${targetRole}`);
    if (targetMessages && targetMessages.length) {
      // `scrollToStart` (e.g. opening a conversation) aligns the FIRST match
      // with the viewport top so the history is shown from the beginning.
      // Otherwise align the newest match with the top (resume / latest reply).
      const targetMessage = scrollToStart
        ? targetMessages[0]
        : targetMessages[targetMessages.length - 1];
      scrollToMessage(targetMessage, "auto");
      return;
    }
    const assistantMessages = selectors.messageList.querySelectorAll(".chat-message.assistant");
    if (assistantMessages && assistantMessages.length) {
      scrollToMessage(assistantMessages[assistantMessages.length - 1], "auto");
    } else {
      selectors.messageList.scrollTop = selectors.messageList.scrollHeight;
    }
  } catch (e) {
    // best-effort: if anything fails, fall back to scrolling to bottom
    selectors.messageList.scrollTop = selectors.messageList.scrollHeight;
  }
}

function renderConversationSection(title, conversations = []) {
  const fragment = document.createDocumentFragment();
  const section = document.createElement("div");
  section.className = "conversation-list-section";
  const heading = document.createElement("div");
  heading.className = "conversation-list-section-title";
  heading.textContent = title;
  section.appendChild(heading);
  const list = document.createElement("div");
  list.className = "list-group";
  conversations.forEach((convo) => {
    const item = document.createElement("a");
    item.href = `/project/${encodeURIComponent(state.selectedProjectId || "")}/chat/${encodeURIComponent(convo.id)}`;
    item.className = "list-group-item list-group-item-action";
    if (convo.id === state.conversationId) {
      item.classList.add("active");
    }
    item.innerHTML = `
      <div class=\"d-flex w-100 justify-content-between gap-2\">
        <strong>${escapeHtml(convo.title || "Untitled")}</strong>
        <small>${new Date(convo.updated_at).toLocaleString()}</small>
      </div>
    `;
    // A plain left-click navigates in place; modifier or middle clicks fall through to the
    // browser so the chat can be opened in a new window/tab (it is a real link now).
    item.addEventListener("click", (event) => {
      if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) {
        return;
      }
      event.preventDefault();
      selectConversation(convo.id, { push: true });
    });
    list.appendChild(item);
  });
  section.appendChild(list);
  fragment.appendChild(section);
  return fragment;
}

function renderConversationList(conversations = []) {
  selectors.conversationList.innerHTML = "";
  if (!state.selectedProjectId) {
    selectors.conversationList.innerHTML =
      '<div class=\"text-muted\">Create or select a project to view conversations.</div>';
    return;
  }
  if (!conversations.length) {
    selectors.conversationList.innerHTML = '<div class=\"text-muted\">No conversations yet.</div>';
    return;
  }
  const favorites = conversations.filter((convo) => convo.favorite);
  const regular = conversations.filter((convo) => !convo.favorite);
  if (favorites.length) {
    selectors.conversationList.appendChild(renderConversationSection("Favorites", favorites));
  }
  if (regular.length) {
    selectors.conversationList.appendChild(renderConversationSection("Conversations", regular));
  }
}

async function toggleConversationFavorite(conversationId, favorite) {
  try {
    const response = await apiRequest(`/conversations/${conversationId}/favorite`, {
      method: "POST",
      body: JSON.stringify({ favorite }),
    });
    if (conversationId === state.conversationId) {
      applyConversationFavorite(response);
    }
    await loadConversations();
  } catch (error) {
    alertAndLogError(error, `Failed to ${favorite ? "favorite" : "unfavorite"} conversation`);
  }
}

export async function loadConversations() {
  if (!state.selectedProjectId) {
    renderConversationList([]);
    return;
  }
  const requestId = ++conversationListRequestId;
  const projectId = state.selectedProjectId;
  try {
    const encodedProject = encodeURIComponent(projectId);
    const data = await apiRequest(`/conversations?projectId=${encodedProject}`);
    if (requestId !== conversationListRequestId || state.selectedProjectId !== projectId) {
      return;
    }
    renderConversationList(data);
  } catch (error) {
    if (requestId !== conversationListRequestId || state.selectedProjectId !== projectId) {
      return;
    }
    console.error(error);
    logError("Failed to load conversations", error);
  }
}

export async function selectConversation(conversationId, { push = false } = {}) {
  try {
    const convo = await apiRequest(`/conversations/${conversationId}`);
    if (state.editingContext && state.editingContext.conversationId !== conversationId) {
      clearEditingContext();
    }
    state.conversationId = conversationId;
    state.conversationProjectId = convo.project_id;
    applyConversationFavorite(convo);
    state.searchAgentEnabled = !!convo.search_agent_enabled;
    state.pendingSearchAgentEnabled = null;
    updateSearchAgentToggleUi();
    applyConversationMemorySettings(convo);
    state.conversationProvider = convo.provider || "";
    reloadAdvisorsForActiveProject();
    if (state.selectedProjectId !== convo.project_id) {
      state.selectedProjectId = convo.project_id;
      updateSelectedProjectLabel();
      renderProjectList(state.projects);
    }
    state.activeProjectId = null;
    selectors.title.textContent = convo.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(convo.updated_at).toLocaleString()}`;
    renderMessages(convo.messages, { scrollToStart: true, scrollTargetRole: "user" });
    loadCanvasFromConversation(convo);
    updateConversationProjectLabel();
    await loadConversations();
    revealActiveSidebarItem();
    updateUrl({ project: state.conversationProjectId || state.selectedProjectId, chat: conversationId, push });
  } catch (error) {
    alertAndLogError(error, "Failed to load conversation");
  }
}

async function submitMessage() {
  if (state.loading) return;
  const message = selectors.messageInput.value;
  const success = await sendChatMessage(message);
  if (success) {
    selectors.messageInput.value = "";
    autoResizeMessageInput();
  }
}

// Double-click on the chat title turns it into an input in place: Enter saves, Esc or blur cancels.
function startInlineConversationRename() {
  const title = selectors.title;
  if (!title || !state.conversationId || title.querySelector("input")) return;

  const current = title.textContent || "";
  const input = document.createElement("input");
  input.type = "text";
  input.className = "form-control form-control-sm";
  input.value = current;
  input.maxLength = 200;
  input.setAttribute("aria-label", "Conversation title");
  title.textContent = "";
  title.appendChild(input);
  input.focus();
  input.select();

  let finished = false;
  const cancel = () => {
    if (finished) return;
    finished = true;
    title.textContent = current;
  };
  const save = async () => {
    if (finished) return;
    const desired = input.value.trim();
    if (!desired || desired === current) {
      cancel();
      return;
    }
    finished = true;
    try {
      await apiRequest(`/conversations/${state.conversationId}/rename`, {
        method: "POST",
        body: JSON.stringify({ title: desired }),
      });
      title.textContent = desired;
      await loadConversations();
    } catch (error) {
      title.textContent = current;
      alertAndLogError(error, "Failed to rename conversation");
    }
  };

  input.addEventListener("keydown", (event) => {
    if (event.key === "Enter") {
      event.preventDefault();
      save();
    } else if (event.key === "Escape") {
      event.preventDefault();
      cancel();
    }
  });
  input.addEventListener("blur", cancel);
}

async function renameConversation() {
  if (!state.conversationId) {
    alert("Select a conversation first.");
    return;
  }
  const desired = prompt("New title", selectors.title.textContent || "Conversation");
  if (!desired) return;
  try {
    await apiRequest(`/conversations/${state.conversationId}/rename`, {
      method: "POST",
      body: JSON.stringify({ title: desired }),
    });
    selectors.title.textContent = desired;
    await loadConversations();
  } catch (error) {
    alertAndLogError(error, "Failed to rename conversation");
  }
}

async function regenerateConversationTitle() {
  if (!state.conversationId) {
    alert("Select a conversation first.");
    return;
  }
  const button = selectors.regenerateTitleBtn;
  button?.classList.add("is-regenerating");
  if (button) button.disabled = true;
  try {
    const payload = await apiRequest(`/conversations/${state.conversationId}/regenerate-title`, {
      method: "POST",
    });
    selectors.title.textContent = payload.title;
    await loadConversations();
  } catch (error) {
    alertAndLogError(error, "Failed to regenerate title");
  } finally {
    button?.classList.remove("is-regenerating");
    if (button) button.disabled = false;
  }
}

async function duplicateConversation() {
  if (!state.conversationId) {
    alert("Select a conversation first.");
    return;
  }
  try {
    const detail = await apiRequest(`/conversations/${state.conversationId}/duplicate`, {
      method: "POST",
    });
    state.conversationId = detail.id;
    state.conversationProjectId = detail.project_id;
    applyConversationFavorite(detail);
    state.searchAgentEnabled = !!detail.search_agent_enabled;
    state.pendingSearchAgentEnabled = null;
    updateSearchAgentToggleUi();
    applyConversationMemorySettings(detail);
    clearEditingContext();
    selectors.title.textContent = detail.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(detail.updated_at).toLocaleString()}`;
    renderMessages(detail.messages);
    state.canvasMarkdown = detail.canvas_markdown || "";
    loadCanvasFromConversation(detail);
    updateConversationProjectLabel();
    await loadConversations();
    updateUrl({ project: detail.project_id || state.selectedProjectId, chat: detail.id });
    logEvent(`Conversation duplicated as "${detail.title}"`, "success");
  } catch (error) {
    alertAndLogError(error, "Failed to duplicate conversation");
  }
}

export async function exportConversation() {
  if (!state.conversationId) {
    alert("Select a conversation first.");
    return;
  }
  try {
    const body = await apiRequest(`/conversations/${state.conversationId}/export`, {
      method: "GET",
    });
    const filename = `conversation-${state.conversationId}.openai.json`;
    const blob = new Blob([JSON.stringify(body, null, 2)], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
    logEvent("Conversation exported as OpenAI chat completion JSON", "success");
  } catch (error) {
    alertAndLogError(error, "Failed to export conversation");
  }
}

export function prepareNewConversation({ push = false } = {}) {
  if (!state.selectedProjectId) {
    alert("Create or select a project first.");
    return;
  }
  clearEditingContext();
  state.conversationId = null;
  state.conversationProvider = "";
  state.conversationProjectId = state.selectedProjectId;
  state.conversationFavorite = false;
  state.pendingSearchAgentEnabled = state.searchAgentEnabled;
  updateFavoriteConversationUi();
  updateSearchAgentToggleUi();
  updateMemoryControlsUi();
  state.activeProjectId = null;
  selectors.title.textContent = "Start chatting";
  selectors.lastUpdated.textContent = "New conversation";
  renderMessages([]);
  resetCanvasForNewConversation();
  updateConversationProjectLabel();
  updateUrl({ project: state.selectedProjectId, chat: null, push });
  loadConversations();
}

// Opens the project/chat encoded in the URL (if any) after the workspace has
// loaded, so a page reload reopens the same chat.
export async function restoreFromUrl() {
  const { project, chat } = readUrlState();
  await navigateFromUrlState({ project, chat });
}

// Applies a project/chat state from the URL without adding a history entry.
// Used by page restore and by browser back/forward (via popstate).
export async function navigateFromUrlState({ project, chat }) {
  if (project && state.selectedProjectId !== project) {
    state.selectedProjectId = project;
    updateSelectedProjectLabel();
    renderProjectList(state.projects);
    await loadDocumentsForProject(project);
    await loadConversations();
  }
  if (chat) {
    await selectConversation(chat, { push: false });
    scrollToMessageFromHash();
  } else if (project && state.conversationId) {
    // Back/forward from a conversation to a project: leave the conversation view
    // and show the project without adding another history entry.
    await selectProject(project, { push: false });
  }
}

async function deleteConversation() {
  if (!state.conversationId) {
    alert("Select a conversation first.");
    return;
  }
  const confirmDelete = confirm("Delete this conversation permanently?");
  if (!confirmDelete) {
    return;
  }
  try {
    await apiRequest(`/conversations/${state.conversationId}`, {
      method: "DELETE",
    });
    prepareNewConversation();
    await loadConversations();
  } catch (error) {
    alertAndLogError(error, "Failed to delete conversation");
  }
}

async function compactConversation() {
  if (!state.conversationId) {
    alert("Select a conversation first.");
    return;
  }
  const confirmCompact = confirm("This will replace the entire history with a concise summary. Continue?");
  if (!confirmCompact) {
    return;
  }
  try {
    const detail = await apiRequest(`/conversations/${state.conversationId}/compact`, {
      method: "POST",
    });
    renderMessages(detail.messages);
    selectors.lastUpdated.textContent = `Updated ${new Date(detail.updated_at).toLocaleString()}`;
    await loadConversations();
  } catch (error) {
    alertAndLogError(error, "Failed to compact conversation");
  }
}

async function moveConversationToProject() {
  if (!state.conversationId) {
    alert("Select a conversation first.");
    return;
  }
  if (!state.projects.length) {
    alert("Create a project first.");
    return;
  }

  if (!selectors.moveConversationProjectSelect) {
    alert("Move dialog is not available.");
    return;
  }

  const options = ['<option value="">Choose a project...</option>'];
  for (const project of state.projects) {
    const selected = project.id === state.conversationProjectId ? " selected" : "";
    const currentSuffix = project.id === state.conversationProjectId ? " (current)" : "";
    options.push(`<option value="${escapeHtml(project.id)}"${selected}>${escapeHtml(project.name)}${currentSuffix}</option>`);
  }
  selectors.moveConversationProjectSelect.innerHTML = options.join("");
  getMoveConversationModal()?.show();
}

async function submitMoveConversation(event) {
  event.preventDefault();
  const targetProjectId = selectors.moveConversationProjectSelect?.value || "";
  const target = state.projects.find((project) => project.id === targetProjectId);
  if (!target) {
    alert("Project not found.");
    return;
  }
  if (target.id === state.conversationProjectId) {
    alert("Conversation is already assigned to that project.");
    return;
  }
  try {
    const detail = await apiRequest(`/conversations/${state.conversationId}/move`, {
      method: "POST",
      body: JSON.stringify({ project_id: target.id }),
    });
    state.conversationProjectId = detail.project_id;
    applyConversationFavorite(detail);
    applyConversationMemorySettings(detail);
    selectors.title.textContent = detail.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(detail.updated_at).toLocaleString()}`;
    renderMessages(detail.messages);
    loadCanvasFromConversation(detail);
    updateConversationProjectLabel();
    state.selectedProjectId = detail.project_id;
    updateSelectedProjectLabel();
    await loadConversations();
    renderProjectList(state.projects);
    updateUrl({ project: detail.project_id, chat: detail.id });
    getMoveConversationModal()?.hide();
  } catch (error) {
    alertAndLogError(error, "Failed to move conversation");
  }
}

export async function interruptConversation(spokenText) {
  if (!state.conversationId) {
    return;
  }
  const spoken = (spokenText || "").trim();
  if (!spoken) {
    return;
  }
  try {
    const detail = await apiRequest(`/conversations/${state.conversationId}/interrupt`, {
      method: "POST",
      body: JSON.stringify({ spoken_text: spoken }),
    });
    state.conversationId = detail.id;
    applyConversationFavorite(detail);
    applyConversationMemorySettings(detail);
    selectors.title.textContent = detail.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(detail.updated_at).toLocaleString()}`;
    renderMessages(detail.messages);
    loadCanvasFromConversation(detail);
    logEvent("Assistant playback interrupted", "info");
  } catch (error) {
    logError("Failed to interrupt assistant playback", error);
  }
}

// Lightweight fallback Markdown -> HTML (very small subset). Used if a full parser like `marked` isn't available.
function simpleMarkdownToHtml(md) {
  if (!md) return "";
  // Normalize line endings
  const lines = md.replace(/\r\n/g, "\n").split("\n");
  let inList = false;
  let inCodeBlock = false;
  let codeBlockLang = "";
  const out = [];
  for (let i = 0; i < lines.length; i++) {
    let line = lines[i];
    // Code fence
    const fence = line.match(/^```\s*(\S*)\s*$/);
    if (fence) {
      if (!inCodeBlock) {
        inCodeBlock = true;
        codeBlockLang = fence[1] || "";
        out.push(`<pre><code class="language-${escapeHtml(codeBlockLang)}">`);
      } else {
        inCodeBlock = false;
        out.push(`</code></pre>`);
      }
      continue;
    }
    if (inCodeBlock) {
      out.push(escapeHtml(line) + "\n");
      continue;
    }
    // Horizontal rule
    if (/^\s*-{3,}\s*$/.test(line)) {
      out.push("<hr>");
      continue;
    }
    // Headings
    const heading = line.match(/^\s{0,3}(#{1,6})\s+(.*)$/);
    if (heading) {
      const level = heading[1].length;
      const text = heading[2];
      out.push(`<h${level}>${escapeHtml(text)}</h${level}>`);
      continue;
    }
    // Unordered list
    const ul = line.match(/^\s*[-*+]\s+(.*)$/);
    if (ul) {
      if (!inList) {
        inList = true;
        out.push("<ul>");
      }
      out.push(`<li>${escapeHtml(ul[1])}</li>`);
      // If next line is not a list item, close the list
      const next = lines[i + 1] || "";
      if (!/^\s*[-*+]\s+/.test(next)) {
        inList = false;
        out.push("</ul>");
      }
      continue;
    }
    // Paragraph or blank
    if (line.trim() === "") {
      out.push("");
    } else {
      // Inline code `code`
      let txt = escapeHtml(line)
        .replace(/`([^`]+)`/g, "<code>$1</code>")
        // Bold **text**
        .replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>")
        // Italic *text*
        .replace(/\*([^*]+)\*/g, "<em>$1</em>");
      out.push(`<p>${txt}</p>`);
    }
  }
  return out.join("\n");
}

export function registerChatEvents() {
  selectors.newConversationBtn.addEventListener("click", () => prepareNewConversation({ push: true }));
  selectors.jumpToTopBtn?.addEventListener("click", jumpToTop);
  selectors.jumpToBottomBtn?.addEventListener("click", jumpToBottom);
  selectors.jumpToPreviousMessageBtn?.addEventListener("click", jumpToPreviousMessage);
  selectors.jumpToNextMessageBtn?.addEventListener("click", jumpToNextMessage);
  const isTouchDevice =
    typeof window.matchMedia === "function" &&
    window.matchMedia("(pointer: coarse)").matches;

  // Prevent native form submission (Send button is type="submit") from reloading the page.
  selectors.messageForm?.addEventListener("submit", (event) => {
    event.preventDefault();
    submitMessage();
  });

  if (!isTouchDevice) {
    // Desktop with physical keyboard: Enter submits, Shift+Enter adds newline.
    selectors.messageInput.addEventListener("keydown", (event) => {
      if (event.key !== "Enter") return;
      event.preventDefault();
      if (event.shiftKey) {
        // Shift+Enter inserts a newline instead of submitting.
        const start = selectors.messageInput.selectionStart;
        const end = selectors.messageInput.selectionEnd;
        const value = selectors.messageInput.value;
        selectors.messageInput.value = value.slice(0, start) + "\n" + value.slice(end);
        selectors.messageInput.selectionStart = selectors.messageInput.selectionEnd = start + 1;
        return;
      }
      submitMessage();
    });
  }
  selectors.messageInput.addEventListener("input", autoResizeMessageInput);
  window.addEventListener("resize", autoResizeMessageInput);
  autoResizeMessageInput();
  openMessageInputMaximize =
    setupMaximizeEditor(selectors.maximizeMessageInputBtn, selectors.messageInput, {
      title: "Chat message",
      onClose: () => {
        // Closing an unchanged per-message maximize view must not leave edit mode active.
        if (maximizedMessageText !== null && selectors.messageInput.value === maximizedMessageText) {
          clearEditingContext();
          selectors.messageInput.value = "";
          autoResizeMessageInput();
        }
        maximizedMessageText = null;
      },
    })?.open ?? null;
  selectors.cancelEditBtn?.addEventListener("click", () => {
    clearEditingContext();
    selectors.messageInput.value = "";
    autoResizeMessageInput();
  });
  selectors.renameBtn.addEventListener("click", renameConversation);
  selectors.regenerateTitleBtn?.addEventListener("click", regenerateConversationTitle);
  selectors.title?.addEventListener("dblclick", startInlineConversationRename);
  selectors.favoriteConversationBtn?.addEventListener("click", () => {
    if (!state.conversationId) {
      return;
    }
    toggleConversationFavorite(state.conversationId, !state.conversationFavorite);
  });
  selectors.deleteBtn.addEventListener("click", deleteConversation);
  selectors.compactBtn.addEventListener("click", compactConversation);
  selectors.duplicateBtn?.addEventListener("click", duplicateConversation);
  selectors.moveConversationBtn?.addEventListener("click", moveConversationToProject);
  selectors.exportConversationBtn?.addEventListener("click", exportConversation);
  selectors.moveConversationForm?.addEventListener("submit", submitMoveConversation);
  selectors.searchToolToggle?.addEventListener("change", (event) => {
    setSearchAgentEnabled(event.target.checked);
  });
  selectors.memoryScopeSelect?.addEventListener("change", (event) => {
    setMemorySettings({ memoryScope: event.target.value || "none" });
  });
  selectors.automaticMemoryReadToggle?.addEventListener("change", (event) => {
    setMemorySettings({ automaticMemoryRead: event.target.checked });
  });
  selectors.memoryWriteToggle?.addEventListener("change", (event) => {
    setMemorySettings({ memoryWriteEnabled: event.target.checked });
  });
  updateMemoryControlsUi();
  updateFavoriteConversationUi();
}
