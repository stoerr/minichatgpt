import { apiRequest } from "./api-client.js";
import { state } from "./state.js";
import { logError } from "./activity-log.js";
import { selectors } from "./selectors.js";
import { getProjectById } from "./projects.js";
import { stripDirectiveFences } from "./chat.js";

let advisorDefinitions = [];
const advisorState = {};
let loadedProjectId = null;

// Map of advisor id -> its button element in the advisors bar, used to open the
// advisor chat popover after a one-shot/manual run for that advisor.
const advisorButtons = {};

// Keep only one advisor message popover open at a time.
let activePopover = null;
let activeBtn = null;
let popoverClickHandler = null;
let popoverEscHandler = null;
let popoverListenerTimer = null;
let popoverResizeHandler = null;

// The project whose advisors should be shown/edited: the active conversation's
// project, falling back to the selected project. Advisors are per-project, so
// without an active project there is nothing to configure.
function activeProjectId() {
  return state.conversationProjectId || state.selectedProjectId || null;
}

export async function initializeAdvisorsUi() {
  await loadAdvisors(activeProjectId());
  renderAdvisorsBar();
}

/**
 * (Re)load the advisors for the currently active project. Returns the loaded
 * project id, or null when no project is active (advisors cleared).
 */
export async function reloadAdvisorsForActiveProject() {
  const projectId = activeProjectId();
  if (projectId !== loadedProjectId) {
    await loadAdvisors(projectId);
  }
  renderAdvisorsBar();
  return projectId;
}

async function loadAdvisors(projectId) {
  advisorDefinitions = [];
  // Advisor state (pending/message) is per-project; discard it when the project
  // changes so no stale results leak from the previous project's advisors.
  if (loadedProjectId !== projectId) {
    for (const key of Object.keys(advisorState)) {
      delete advisorState[key];
    }
  }
  loadedProjectId = projectId;
  if (!projectId) {
    return;
  }
  try {
    // Append a timestamp so the browser never serves a stale GET that
    // predates the V9 enabled column (H2 with ddl-auto:none means there's
    // no fallback if the column truly doesn't exist yet).
    advisorDefinitions = await apiRequest(
      `/projects/${encodeURIComponent(projectId)}/advisors?t=${Date.now()}`,
    );
    for (const def of advisorDefinitions) {
      // Preserve any in-progress pending/chat state for advisors we already
      // know about; only init state for newly added advisors.
      if (!advisorState[def.id]) {
        advisorState[def.id] = { chat: [], pending: false };
      }
    }
  } catch (error) {
    logError("Failed to load advisors", error);
    advisorDefinitions = [];
  }
}

/**
 * Persist the per-conversation chat provider override. "auto"/"" clears the override
 * so the global/server default applies. Re-renders the bar to keep the DDL in sync.
 */
async function setConversationProvider(value) {
  const provider = (value || "").trim();
  const normalized = provider === "auto" ? "" : provider;
  state.conversationProvider = normalized;
  if (!state.conversationId) {
    renderAdvisorsBar();
    return;
  }
  try {
    await apiRequest(`/conversations/${state.conversationId}/provider`, {
      method: "POST",
      body: JSON.stringify({ provider: normalized }),
    });
  } catch (error) {
    logError("Failed to save chat provider", error);
  }
  renderAdvisorsBar();
}

export function refreshAdvisorsBar() {
  renderAdvisorsBar();
}

function renderAdvisorsBar() {
  // In the chat view the advisors live inline in the conversation header, right
  // after the project label; in the project view they sit under the project
  // header. Populate whichever container matches the view we are in.
  const inProjectView = !!state.activeProjectId;
  const nextBar = inProjectView
    ? selectors.advisorsBarProject
    : selectors.advisorsBar;
  if (!nextBar) return;

  const projectId = activeProjectId();

  disposeActivePopover();

  // Only one advisors bar is ever shown: always clear and hide the one not on
  // screen, otherwise switching between the project view and a conversation
  // leaves the other bar populated and (both bars visible) duplicates the bar
  // until a reload.
  const bars = [selectors.advisorsBar, selectors.advisorsBarProject];
  for (const b of bars) {
    if (b && b !== nextBar) {
      b.innerHTML = "";
      b.classList.add("d-none");
    }
  }

  const bar = nextBar;
  bar.innerHTML = "";
  bar.classList.remove("d-none");

  // Advisors are per-project: without an active project there is nothing to
  // configure, so the whole bar (including the settings button) is hidden.
  if (!projectId) {
    bar.classList.add("d-none");
    return;
  }

  // Chat provider override (default = use the global setting). Shown for existing
  // conversations and for a new one (value applied and saved with its first message).
  // Sits directly after the project label.
  {
    const providerLabel = document.createElement("span");
    providerLabel.className = "advisors-bar-label";
    providerLabel.textContent = "Provider";
    bar.appendChild(providerLabel);

    const providerSelect = document.createElement("select");
    providerSelect.className = "form-select form-select-sm advisors-bar-provider";
    providerSelect.title = state.conversationId
      ? "Chat provider for this conversation (default = global setting)"
      : "Chat provider for the new conversation (default = global setting)";
    const options = [
      { value: "", label: "Default" },
      { value: "openai", label: "OpenAI" },
      { value: "anthropic", label: "Anthropic" },
    ];
    for (const opt of options) {
      const option = document.createElement("option");
      option.value = opt.value;
      option.textContent = opt.label;
      if ((state.conversationProvider || "") === opt.value) {
        option.selected = true;
      }
      providerSelect.appendChild(option);
    }
    providerSelect.addEventListener("change", () => {
      setConversationProvider(providerSelect.value);
    });
    bar.appendChild(providerSelect);
  }

  // The configure button must always be reachable, even without an active
  // conversation or any advisors, so users can add advisors back. It sits right
  // after the provider selector, before the advisor icons.
  const settingsBtn = document.createElement("button");
  settingsBtn.type = "button";
  settingsBtn.className = "btn btn-sm btn-outline-secondary";
  settingsBtn.title = "Configure advisors";
  settingsBtn.textContent = "⚙️";
  settingsBtn.addEventListener("click", openAdvisorEditor);
  bar.appendChild(settingsBtn);

  // Per-advisor buttons open that advisor's chat. They show whenever a project is
  // active — in a conversation the advisor analyses the conversation, and in the
  // project view the icons stay visible so the advisor chat remains reachable
  // (the analysis/context then has no conversation history to draw on).
  for (const def of advisorDefinitions) {
    const s = advisorState[def.id];
    const btn = document.createElement("button");
    btn.type = "button";
    advisorButtons[def.id] = btn;

    if (!def.enabled) {
      // Switched-off advisors stay visible but are clearly greyed out (no
      // colour, dimmed) and do not run automatically. The heavy greying
      // makes them read as "off", in contrast to an enabled advisor that is
      // merely idle. Clicking still triggers a one-shot run.
      btn.className = "btn btn-sm btn-outline-secondary advisor-off";
      btn.title = `${def.name}: switched off — click to run`;
      btn.textContent = def.icon;
      const offMark = document.createElement("span");
      offMark.className = "advisor-off-mark";
      offMark.textContent = "✕";
      offMark.setAttribute("aria-hidden", "true");
      btn.appendChild(offMark);
      btn.addEventListener("click", () => runAdvisorManual(def));
    } else if (s.pending) {
      btn.className = "btn btn-sm btn-outline-secondary";
      btn.disabled = true;
      btn.title = `${def.name}: analyzing…`;
      btn.replaceChildren(createSpinningAdvisorIcon(def));
    } else if (advisorHasChat(def)) {
      // A chat exists. Only a substantial tip (>5 chars) is highlighted as
      // "active"; shorter replies keep a neutral look but still open the
      // advisor chat on click.
      const hasTip = advisorHasTip(def);
      btn.className = hasTip
        ? "btn btn-sm btn-warning fw-bold"
        : "btn btn-sm btn-outline-secondary";
      btn.title = `${def.name}: click to chat`;
      btn.textContent = def.icon;
      btn.addEventListener("click", () => showAdvisorChat(def, btn));
    } else {
      btn.className = "btn btn-sm btn-outline-secondary";
      btn.title = `${def.name}: click to chat`;
      btn.textContent = def.icon;
      btn.addEventListener("click", () => showAdvisorChat(def, btn));
    }

    bar.appendChild(btn);
  }
}

function renderMarkdownToElement(text) {
  text = stripDirectiveFences(text);
  const div = document.createElement("div");
  const hasMarked =
    typeof window.marked === "function" ||
    (window.marked && typeof window.marked.parse === "function");
  const hasPurify =
    window.DOMPurify &&
    (typeof window.DOMPurify.sanitize === "function" ||
      (window.DOMPurify.default &&
        typeof window.DOMPurify.default.sanitize === "function"));

  if (hasMarked) {
    try {
      const rawHtml =
        typeof window.marked === "function"
          ? window.marked(text || "")
          : window.marked.parse(text || "");
      if (hasPurify) {
        const purify = window.DOMPurify.sanitize
          ? window.DOMPurify
          : window.DOMPurify.default;
        div.innerHTML = purify.sanitize(rawHtml);
      } else {
        div.innerHTML = rawHtml;
      }
    } catch (e) {
      div.textContent = text;
    }
  } else {
    div.textContent = text;
  }
  return div;
}

function disposeActivePopover() {
  clearTimeout(popoverListenerTimer);
  popoverListenerTimer = null;
  if (popoverResizeHandler) {
    window.removeEventListener("resize", popoverResizeHandler);
    popoverResizeHandler = null;
  }
  if (popoverClickHandler) {
    document.removeEventListener("click", popoverClickHandler);
    popoverClickHandler = null;
  }
  if (popoverEscHandler) {
    document.removeEventListener("keydown", popoverEscHandler);
    popoverEscHandler = null;
  }
  if (activePopover) {
    activePopover.dispose();
    activePopover = null;
    activeBtn = null;
  }
  removeAdvisorBackdrop();
}

// Open (or toggle) the advisor-chat popover for the given advisor. The popover is
// enlarged and shows the advisor's ephemeral chat thread with an editable input.
function showAdvisorChat(def, btn) {
  if (!btn) return;

  // If this popover is already open for this button, just close it.
  if (activePopover && activeBtn === btn) {
    disposeActivePopover();
    return;
  }

  // Replace the previous popover and its outside-click listener.
  disposeActivePopover();
  activeBtn = btn;

  const chatEl = buildAdvisorChatContent(def);
  activePopover = new window.bootstrap.Popover(btn, {
    title: `${def.icon} ${def.name}`,
    content: chatEl,
    trigger: "manual",
    animation: false,
    placement: "bottom",
    html: true,
    // Popper rewrites position/transform on every update (scroll, resize,
    // content change), which moved the popover off-viewport after our clamp.
    // An afterWrite modifier re-pins it after each Popper write.
    popperConfig: (defaultConfig) => ({
      ...defaultConfig,
      modifiers: [
        ...(defaultConfig.modifiers || []),
        {
          name: "advisorChatViewport",
          enabled: true,
          phase: "afterWrite",
          fn: ({ state }) => pinAdvisorChatToViewport(state.elements.popper),
        },
      ],
    }),
  });
  activePopover.show();
  // Custom header: advisor label on the left, a close ("×") button on the right.
  // Built into the rendered header (not the title option) so the close button
  // is the actual DOM node and its click handler stays wired.
  const header = activePopover
    ._getTipElement?.()
    ?.querySelector?.(".popover-header");
  if (header) {
    header.classList.add("advisor-chat-title");
    header.replaceChildren();
    const titleSpan = document.createElement("span");
    titleSpan.className = "advisor-chat-title-text";
    titleSpan.textContent = `${def.icon} ${def.name}`;
    // Re-run the whole advisor: regenerate the answer for the current chat
    // thread (dropping the previous assistant reply), keeping the thread open.
    const rerunBtn = document.createElement("button");
    rerunBtn.type = "button";
    rerunBtn.className =
      "btn btn-sm btn-outline-secondary advisor-chat-rerun-all";
    rerunBtn.textContent = "↻ rerun";
    rerunBtn.title = "Re-run this advisor with the current conversation context";
    rerunBtn.addEventListener("click", () => {
      rerunAdvisor(def);
    });
    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "btn-close advisor-chat-close";
    closeBtn.setAttribute("aria-label", "Close");
    closeBtn.title = "Close (Esc)";
    closeBtn.addEventListener("click", () => disposeActivePopover());
    header.appendChild(titleSpan);
    header.appendChild(rerunBtn);
    header.appendChild(closeBtn);
  }

  // The result window is much wider than Bootstrap's default popover (4x,
  // clamped to the viewport by CSS). For leftmost advisor buttons that can push
  // it past the right edge of the screen, so shift it left to keep it visible.
  // A tall popover can likewise overflow the top/bottom of the viewport, so
  // clamp it fully inside the window (top, height, left and width).
  clampPopoverToViewport(activePopover);
  // Bootstrap/Popper positions the popover when the content settles (fonts
  // load, images render), and again on the shown event, so clamp again after
  // opening and whenever the viewport is resized. Repeated clamps are
  // idempotent (they just re-pin the same full-viewport geometry).
  const tipElForShown = activePopover?._getTipElement?.();
  tipElForShown?.addEventListener?.(
    "shown.bs.popover",
    () => {
      if (activePopover) clampPopoverToViewport(activePopover);
    },
    { once: true },
  );
  window.setTimeout(() => {
    if (activePopover) clampPopoverToViewport(activePopover);
  }, 50);
  if (!popoverResizeHandler) {
    popoverResizeHandler = () => {
      if (activePopover) clampPopoverToViewport(activePopover);
    };
    window.addEventListener("resize", popoverResizeHandler);
  }

  // Close on click outside; keep the chat so it can be viewed again.
  popoverClickHandler = (e) => {
    const insideElement =
      btn.contains(e.target) ||
      (e.target && e.target.closest && e.target.closest(".popover"));
    if (insideElement) return;
    // A click that synchronously re-renders the thread (e.g. the "run" button)
    // detaches the click target before the event bubbles here, so closest()
    // above can no longer see the popover. Fall back to the click coordinates.
    const tip = activePopover?._getTipElement?.();
    if (tip) {
      const r = tip.getBoundingClientRect();
      if (
        e.clientX >= r.left &&
        e.clientX <= r.right &&
        e.clientY >= r.top &&
        e.clientY <= r.bottom
      )
        return;
    }
    disposeActivePopover();
  };

  // Close on Escape.
  popoverEscHandler = (e) => {
    if (e.key === "Escape") {
      disposeActivePopover();
    }
  };
  document.addEventListener("keydown", popoverEscHandler);

  // Let the opening click finish before listening for outside clicks.
  popoverListenerTimer = setTimeout(() => {
    popoverListenerTimer = null;
    document.addEventListener("click", popoverClickHandler);
  }, 0);
}

// Keep the currently open popover fully inside the viewport so it never runs
// off the top, bottom, left or right edge of the screen. The popover is
// position:absolute, so we clamp its bounding rect against the window. Only the
// message thread scrolls (it is a capped flex child), so we set a hard
// max-height here but do NOT make the whole popover scroll — that would drag
// Make the currently open advisor popover behave like a near-full-screen modal:
// it fills most of the viewport and is centered, and a darkened backdrop is
// shown behind it to signal that the rest of the page is not interactive now.
// Only the message thread scrolls (it is a capped flex child), so the header
// and composing input stay fixed.
function clampPopoverToViewport(popover) {
  if (typeof popover._getTipElement !== "function") return;
  const tipEl = popover._getTipElement();
  if (!tipEl) return;
  pinAdvisorChatToViewport(tipEl);
  showAdvisorBackdrop();
}

// Fixed geometry for the advisor-chat popover. Called after every Popper write
// (see popperConfig in showAdvisorChat), so Popper's absolute position and
// translate transform cannot push the dialog below the viewport.
function pinAdvisorChatToViewport(tipEl) {
  if (!tipEl) return;
  const MARGIN = 8;
  // Width: fill the viewport minus margin on left/right.
  const width = Math.max(window.innerWidth - 2 * MARGIN, 2 * MARGIN);

  tipEl.classList.add("advisor-chat-modal");
  tipEl.style.position = "fixed";
  tipEl.style.inset = "auto";
  tipEl.style.transform = "none";
  tipEl.style.margin = "0";
  tipEl.style.top = `${MARGIN}px`;
  tipEl.style.left = `${MARGIN}px`;
  tipEl.style.width = `${width}px`;
  tipEl.style.maxWidth = `${width}px`;
  // Don't set height/maxHeight here — let the CSS max-height constrain it.
  // This ensures the header + body + input all fit within the viewport.
  tipEl.style.height = "";
  tipEl.style.maxHeight = "";
}

// A single dark overlay behind the advisor dialog, kept in the DOM for the
// lifetime of the dialog so it dims the rest of the page (modal feel).
let advisorBackdropEl = null;

function showAdvisorBackdrop() {
  if (!advisorBackdropEl) {
    advisorBackdropEl = document.createElement("div");
    advisorBackdropEl.className = "advisor-chat-backdrop";
    document.body.appendChild(advisorBackdropEl);
  }
  // Re-trigger the fade by forcing a reflow between adding and removing the
  // visible class.
  advisorBackdropEl.classList.remove("show");
  void advisorBackdropEl.offsetWidth;
  advisorBackdropEl.classList.add("show");
}

function removeAdvisorBackdrop() {
  if (advisorBackdropEl) {
    advisorBackdropEl.remove();
    advisorBackdropEl = null;
  }
}

// True if the advisor has a chat thread with at least one message.
function advisorHasChat(def) {
  const chat = advisorState[def.id]?.chat;
  return !!(chat && chat.length);
}

// The advisor's first (analysis) message content, used to decide the "active" tip.
function advisorTip(def) {
  const s = advisorState[def.id];
  const m = s?.chat?.find((x) => x.role === "assistant");
  return m ? m.content : "";
}

function advisorHasTip(def) {
  return advisorTip(def).trim().length > 5;
}

// Build the whole content element of the advisor-chat popover: the message
// thread plus the composing input at the bottom.
function buildAdvisorChatContent(def) {
  const wrap = document.createElement("div");
  wrap.className = "advisor-chat";

  const thread = document.createElement("div");
  thread.className = "advisor-chat-thread";
  thread.dataset.role = "advisor-chat-thread";
  wrap.appendChild(thread);

  const footer = document.createElement("div");
  footer.className = "advisor-chat-input";
  const ta = document.createElement("textarea");
  ta.className = "form-control advisor-chat-textarea";
  ta.rows = 1;
  ta.placeholder = `Ask ${def.name}… (Enter to send)`;
  ta.dataset.role = "advisor-chat-input";
  ta.addEventListener("keydown", (e) => {
    if (e.key !== "Enter") return;
    e.preventDefault();
    submitAdvisorInput(def, ta);
  });
  const sendBtn = document.createElement("button");
  sendBtn.type = "button";
  sendBtn.className = "btn btn-sm btn-primary advisor-chat-send";
  sendBtn.textContent = "Send";
  sendBtn.addEventListener("click", () => submitAdvisorInput(def, ta));
  footer.appendChild(ta);
  footer.appendChild(sendBtn);
  wrap.appendChild(footer);

  renderAdvisorChatInto(def, thread);
  return wrap;
}

// Update just one advisor button in place to reflect its current state, without
// rebuilding the whole bar. Used while an advisor runs so the open chat popover
// (anchored to the button) survives the re-render instead of being disposed.
// Icon span that rotates while the advisor is computing.
function createSpinningAdvisorIcon(def) {
  const icon = document.createElement("span");
  icon.className = "advisor-icon-spin";
  icon.textContent = def.icon;
  return icon;
}

function updateAdvisorButton(def) {
  const btn = advisorButtons[def.id];
  if (!btn) return;
  const s = advisorState[def.id];
  btn.disabled = false;
  btn.replaceChildren();
  btn.textContent = def.icon;
  if (!def.enabled) {
    btn.className = "btn btn-sm btn-outline-secondary advisor-off";
    btn.title = `${def.name}: switched off — click to run`;
    const offMark = document.createElement("span");
    offMark.className = "advisor-off-mark";
    offMark.textContent = "✕";
    offMark.setAttribute("aria-hidden", "true");
    btn.appendChild(offMark);
  } else if (s.pending) {
    // Keep the advisor's "active" highlight while it is running, so the state is
    // visible even though the button is disabled.
    btn.className = advisorHasTip(def)
      ? "btn btn-sm btn-warning fw-bold"
      : "btn btn-sm btn-outline-secondary";
    btn.disabled = true;
    btn.title = `${def.name}: analyzing…`;
    btn.replaceChildren(createSpinningAdvisorIcon(def));
  } else if (advisorHasChat(def)) {
    btn.className = advisorHasTip(def)
      ? "btn btn-sm btn-warning fw-bold"
      : "btn btn-sm btn-outline-secondary";
    btn.title = `${def.name}: click to chat`;
  } else {
    btn.className = "btn btn-sm btn-outline-secondary";
    btn.title = `${def.name}: click to chat`;
  }
}

// Re-render the thread inside the currently open popover for advisor `def`.
function refreshAdvisorChat(def) {
  if (!activePopover || !activeBtn || advisorState[activeBtn.dataset.advisorId]) {
    // If the popover isn't open (or we can't identify its advisor) there is
    // nothing to refresh in place.
  }
  const thread = activePopover
    ?._getTipElement()
    ?.querySelector?.(".advisor-chat-thread");
  if (!thread) return;
  renderAdvisorChatInto(def, thread);
}

// Render the advisor's chat message list into the given thread element.
function renderAdvisorChatInto(def, thread) {
  const s = advisorState[def.id];
  const chat = (s && s.chat) || [];
  thread.innerHTML = "";
  if (!chat.length && !s.pending) {
    const hint = document.createElement("div");
    hint.className = "advisor-chat-empty text-muted small";
    hint.textContent =
      "No analysis yet. Ask a question below to talk to this advisor.";
    thread.appendChild(hint);
    return;
  }
  let index = 0;
  for (const m of chat) {
    thread.appendChild(renderAdvisorChatMessage(def, m, index));
    index += 1;
  }
  if (s.pending) {
    const spinner = document.createElement("div");
    spinner.className = "advisor-chat-pending text-muted small";
    spinner.textContent = `${def.icon} ${def.name} is analyzing…`;
    thread.appendChild(spinner);
  }
  thread.scrollTop = thread.scrollHeight;
}

function renderAdvisorChatMessage(def, m, index) {
  const s = advisorState[def.id];
  if (m.role === "user") {
    // User messages stay editable so you can retrigger analysis: editing the
    // textarea updates the stored content, and "run" regenerates the answer
    // from this message, discarding everything after it.
    const box = document.createElement("div");
    box.className = "advisor-chat-user";
    const ta = document.createElement("textarea");
    ta.className = "form-control form-control-sm advisor-chat-user-ta";
    ta.rows = 1;
    ta.value = m.content || "";
    ta.placeholder = "Question";
    ta.addEventListener("input", () => {
      if (s.chat[index]) s.chat[index].content = ta.value;
    });
    const runBtn = document.createElement("button");
    runBtn.type = "button";
    runBtn.className = "btn btn-sm btn-outline-secondary advisor-chat-rerun";
    runBtn.textContent = "↻ run";
    runBtn.title =
      "Regenerate the answer from this question (discards later messages)";
    runBtn.addEventListener("click", () => rerunAdvisorFrom(def, index));
    box.appendChild(ta);
    box.appendChild(runBtn);
    return box;
  }
  const body = document.createElement("div");
  body.className = "advisor-chat-msg assistant";
  const contentEl = renderMarkdownToElement(m.content || "");
  contentEl.style.whiteSpace = "pre-wrap";
  contentEl.style.wordBreak = "break-word";
  body.appendChild(contentEl);
  return body;
}

// Submit a new question typed in the composing input: append it as a user
// message and run the advisor.
async function submitAdvisorInput(def, ta) {
  const s = advisorState[def.id];
  if (s.pending) return;
  const text = ta.value.trim();
  if (!text) return;
  if (!s.chat) s.chat = [];
  s.chat.push({ role: "user", content: text });
  ta.value = "";
  refreshAdvisorChat(def);
  await runAdvisorChat(def);
}

// Re-run the advisor from an edited user message, discarding its answer and all
// later messages.
async function rerunAdvisorFrom(def, userIndex) {
  const s = advisorState[def.id];
  if (s.pending) return;
  if (
    !s.chat ||
    userIndex < 0 ||
    userIndex >= s.chat.length ||
    s.chat[userIndex].role !== "user"
  )
    return;
  // Keep the messages up to and including this user message; drop its answer
  // and everything after it.
  s.chat = s.chat.slice(0, userIndex + 1);
  refreshAdvisorChat(def);
  await runAdvisorChat(def);
}

// Re-run the whole advisor from the chat popover's title bar. The in-dialog chat
// (edits made to questions etc.) is discarded and the advisor re-analyzes the
// full conversation from scratch — the original request is sent to the model
// again — replacing the displayed result in place while keeping the popover open.
async function rerunAdvisor(def) {
  const s = advisorState[def.id];
  if (s.pending || !state.conversationId) return;
  s.pending = true;
  updateAdvisorButton(def);
  refreshAdvisorChat(def);

  // Fetch the current conversation so we have the full message history. Only
  // user and assistant messages are sent, exactly like a manual advisor run.
  let messages = [];
  try {
    const convo = await apiRequest(`/conversations/${state.conversationId}`);
    messages = (convo.messages || [])
      .filter((m) => m.role === "user" || m.role === "assistant")
      .map((m) => ({ role: m.role || "user", content: m.content || "" }));
  } catch (error) {
    logError(`Failed to load conversation for ${def.name}`, error);
    s.pending = false;
    updateAdvisorButton(def);
    return;
  }

  if (messages.length === 0) {
    s.pending = false;
    updateAdvisorButton(def);
    return;
  }

  const project =
    getProjectById(state.conversationProjectId) ||
    getProjectById(state.selectedProjectId);

  try {
    const response = await apiRequest("/advisor", {
      method: "POST",
      body: JSON.stringify({
        messages,
        system_prompt: def.system_prompt,
        project_system_prompt: project?.system_prompt || "",
        canvas_markdown: state.canvasEnabled ? state.canvasMarkdown || "" : "",
      }),
    });
    const reply = (response.reply || "").trim();
    s.chat =
      reply && reply !== "OK" ? [{ role: "assistant", content: reply }] : [];
  } catch (error) {
    logError(`Advisor ${def.name} failed`, error);
    s.chat = [];
  } finally {
    s.pending = false;
    updateAdvisorButton(def);
    refreshAdvisorChat(def);
  }
}

// Run the advisor using the current chat thread as context and append its reply
// as the next assistant message.
async function runAdvisorChat(def) {
  const s = advisorState[def.id];
  if (s.pending) return;
  s.pending = true;
  updateAdvisorButton(def);
  refreshAdvisorChat(def);

  const project =
    getProjectById(state.conversationProjectId) ||
    getProjectById(state.selectedProjectId);

  try {
    const response = await apiRequest("/advisor", {
      method: "POST",
      body: JSON.stringify({
        messages: (s.chat || []).map((m) => ({
          role: m.role,
          content: m.content || "",
        })),
        system_prompt: def.system_prompt,
        project_system_prompt: project?.system_prompt || "",
        canvas_markdown: state.canvasEnabled ? state.canvasMarkdown || "" : "",
      }),
    });
    const reply = (response.reply || "").trim();
    if (reply && reply !== "OK") {
      if (!s.chat) s.chat = [];
      s.chat.push({ role: "assistant", content: reply });
    }
  } catch (error) {
    logError(`Advisor ${def.name} failed`, error);
  } finally {
    s.pending = false;
    updateAdvisorButton(def);
    refreshAdvisorChat(def);
  }
}

export async function notifyAdvisorsOfNewMessages(messages) {
  if (!messages || messages.length < 2) return;

  const messageFilter = messages.map((m) => ({
    role: m.role || "user",
    content: m.content || "",
  }));

  await Promise.all(
    advisorDefinitions
      .filter((def) => def.enabled)
      .map((def) => runAdvisor(def, messageFilter)),
  );
}

async function runAdvisorManual(def) {
  const s = advisorState[def.id];
  if (s.pending) return;

  // Fetch the current conversation so we have the full message history.
  let messages = [];
  try {
    const convo = await apiRequest(`/conversations/${state.conversationId}`);
    messages = convo.messages || [];
  } catch (error) {
    logError(`Failed to load conversation for ${def.name}`, error);
    return;
  }

  // Only consider user and assistant messages.
  const messageFilter = messages
    .filter((m) => m.role === "user" || m.role === "assistant")
    .map((m) => ({ role: m.role || "user", content: m.content || "" }));

  if (messageFilter.length === 0) return;

  await runAdvisor(def, messageFilter, { openAfter: true });
}

async function runAdvisor(def, messages, opts = {}) {
  const s = advisorState[def.id];
  s.pending = true;
  renderAdvisorsBar();

  const project =
    getProjectById(state.conversationProjectId) ||
    getProjectById(state.selectedProjectId);

  try {
    const response = await apiRequest("/advisor", {
      method: "POST",
      body: JSON.stringify({
        messages,
        system_prompt: def.system_prompt,
        project_system_prompt: project?.system_prompt || "",
        canvas_markdown: state.canvasEnabled ? state.canvasMarkdown || "" : "",
      }),
    });

    const reply = (response.reply || "").trim();
    s.chat =
      reply && reply !== "OK" ? [{ role: "assistant", content: reply }] : [];
    if (opts.openAfter && advisorButtons[def.id]) {
      // Open the chat right away so the user can read the result and follow up.
      showAdvisorChat(def, advisorButtons[def.id]);
    }
  } catch (error) {
    logError(`Advisor ${def.name} failed`, error);
    s.chat = [];
  } finally {
    s.pending = false;
    renderAdvisorsBar();
  }
}

export function resetAdvisors() {
  disposeActivePopover();
  for (const def of advisorDefinitions) {
    advisorState[def.id] = { chat: [], pending: false };
  }
  renderAdvisorsBar();
}

async function openAdvisorEditor() {
  const projectId = activeProjectId();
  if (!projectId) {
    return;
  }
  // Load the latest advisor state from the server before showing the editor, so
  // the checkboxes always reflect what is actually persisted (not a stale
  // in-memory copy). The settings button is disabled while this is in flight.
  try {
    await loadAdvisors(projectId);
    renderAdvisorsBar();
  } catch (error) {
    logError("Failed to load advisors", error);
  }
  const modal = createEditorModal(projectId);
  document.body.appendChild(modal);
  modal.addEventListener("close", () => modal.remove(), { once: true });
  modal.showModal();
  // Recompute textarea heights now that the dialog is laid out (autosize ran
  // while it was still hidden, where scrollHeight is 0).
  requestAnimationFrame(() => {
    modal
      .querySelectorAll(".advisor-prompt")
      .forEach((ta) => reapplyAutosize(ta));
  });
  // Open the dialog at its top: reset the scrollable body and make sure the
  // header is visible (an unanchored native <dialog> keeps the previous
  // browser scroll, which can leave the top cut off on short viewports).
  const body = modal.querySelector(".modal-body");
  if (body) body.scrollTop = 0;
  modal.scrollTop = 0;
  modal.scrollIntoView({ block: "start" });
}

function createEditorModal(projectId) {
  const dialog = document.createElement("dialog");
  dialog.id = "advisorEditorModal";
  dialog.className = "advisor-editor-modal";

  dialog.innerHTML = `
    <div class="modal-content">
      <div class="modal-header">
        <h5 class="modal-title">Configure Advisors</h5>
        <button type="button" class="btn-close" data-dismiss="modal" aria-label="Close"></button>
      </div>
      <div class="modal-body">
        <table class="table table-sm">
          <thead>
            <tr>
              <th class="advisor-master-cell">
                <input type="checkbox" class="form-check-input" id="masterAdvisorEnabled"
                  title="Toggle all advisors on/off" aria-label="Toggle all advisors">
              </th>
              <th>Icon</th>
              <th>Name</th>
              <th>Advisor Prompt</th>
              <th class="advisor-delete-cell"></th>
            </tr>
          </thead>
          <tbody id="advisorTableBody">
          </tbody>
        </table>
        <button type="button" class="btn btn-sm btn-primary" id="addAdvisorBtn">+ Add Advisor</button>
      </div>
      <div class="modal-footer">
        <button type="button" class="btn btn-sm btn-outline-secondary" id="cancelBtn">Cancel</button>
        <button type="button" class="btn btn-sm btn-secondary" id="resetBtn">Reset Defaults</button>
        <button type="button" class="btn btn-sm btn-primary" id="saveBtn">Save & Close</button>
      </div>
    </div>
  `;

  const closeBtn = dialog.querySelector(".btn-close");
  closeBtn.addEventListener("click", () => dialog.close());

  const cancelBtn = dialog.querySelector("#cancelBtn");
  cancelBtn.addEventListener("click", () => dialog.close());

  const saveBtn = dialog.querySelector("#saveBtn");
  saveBtn.addEventListener("click", async () => {
    saveBtn.disabled = true;
    try {
      if (await saveAdvisors(dialog, projectId)) {
        dialog.close();
      }
    } finally {
      saveBtn.disabled = false;
    }
  });

  const resetBtn = dialog.querySelector("#resetBtn");
  resetBtn.addEventListener("click", async () => {
    if (confirm("Reset all advisors to defaults?")) {
      try {
        // Read-only: repopulate the window from the server defaults. Nothing is
        // written to the database — persistence only happens on "Save & Close".
        const defaults = await apiRequest(
          `/projects/${encodeURIComponent(projectId)}/advisors/defaults`,
        );
        populateAdvisorTable(dialog, defaults);
      } catch (error) {
        logError("Failed to load default advisors", error);
        alert("Error loading default advisors");
      }
    }
  });

  const addBtn = dialog.querySelector("#addAdvisorBtn");
  addBtn.addEventListener("click", () => addAdvisorRow(dialog));

  const masterAdvisorEnabled = dialog.querySelector("#masterAdvisorEnabled");
  masterAdvisorEnabled.addEventListener("click", () => {
    // Toggle all row checkboxes: if every advisor is on, turn all off; otherwise
    // turn all on. Window-only — persistence waits for "Save & Close".
    const boxes = Array.from(
      dialog.querySelectorAll("#advisorTableBody .advisor-enabled"),
    );
    const allOn = boxes.length > 0 && boxes.every((cb) => cb.checked);
    toggleAllEnabledCheckboxes(dialog, !allOn);
    updateMasterAdvisorEnabled(dialog);
  });

  populateAdvisorTable(dialog);

  return dialog;
}

function toggleAllEnabledCheckboxes(dialog, checked) {
  dialog.querySelectorAll("#advisorTableBody .advisor-enabled").forEach((cb) => {
    cb.checked = checked;
  });
}

/**
 * Keep the tri-state master checkbox in sync with the row checkboxes:
 * checked when all advisors are on, unchecked+indeterminate=false when none are
 * on, and indeterminate when some are on.
 */
function updateMasterAdvisorEnabled(dialog) {
  const master = dialog.querySelector("#masterAdvisorEnabled");
  if (!master) return;
  const boxes = Array.from(
    dialog.querySelectorAll("#advisorTableBody .advisor-enabled"),
  );
  const checked = boxes.filter((cb) => cb.checked).length;
  master.checked = boxes.length > 0 && checked === boxes.length;
  master.indeterminate = checked > 0 && checked < boxes.length;
}

// Append a row of the given advisor (allowing for brand-new rows with a fresh id)
// and keep the tri-state master checkbox in sync. New rows get a unique id not
// in `advisorDefinitions` so saveAdvisors treats them as creates rather than updates.
function appendAdvisorRow(dialog, tbody, def, isNew) {
  // New rows get a unique id that is not in `advisorDefinitions`, so saveAdvisors
  // treats them as creates (POST) rather than updates (PUT).
  const row = document.createElement("tr");
  row.dataset.advisorId = isNew
    ? "advisor-" + Date.now() + "-" + Math.random().toString(36).slice(2, 8)
    : def.id;
  row.innerHTML = `
    <td>
      <input type="checkbox" class="form-check-input advisor-enabled" ${def.enabled ? "checked" : ""} title="Enable advisor">
    </td>
    <td>
      <div class="d-flex align-items-center" style="gap: 1px;">
        <input type="text" class="form-control form-control-sm advisor-icon" value="${escapeHtml(def.icon)}" style="padding: 0.15rem 0.25rem;" maxlength="2" title="Icon character">
        <button type="button" class="btn btn-sm btn-outline-secondary generate-icon-btn" title="Generate icon with AI">✨</button>
      </div>
    </td>
    <td class="advisor-name-cell">
      <input type="text" class="form-control form-control-sm advisor-name" value="${escapeHtml(def.name)}" ${isNew ? 'placeholder="Advisor name"' : ""}>
    </td>
    <td class="advisor-prompt-cell">
      <textarea class="form-control form-control-sm advisor-prompt" rows="2" ${isNew ? 'placeholder="Advisor prompt..."' : ""}>${escapeHtml(def.system_prompt)}</textarea>
    </td>
    <td>
      <button type="button" class="btn btn-sm btn-danger delete-btn">✕</button>
    </td>
  `;

  row.querySelector(".delete-btn").addEventListener("click", () => {
    row.remove();
    updateMasterAdvisorEnabled(dialog);
  });

  row
    .querySelector(".generate-icon-btn")
    .addEventListener("click", (e) => generateAdvisorIcon(e.currentTarget, row));

  row.querySelector(".advisor-enabled").addEventListener("change", () => {
    updateMasterAdvisorEnabled(dialog);
  });

  autosizeTextarea(row.querySelector(".advisor-prompt"), 10, 2);

  tbody.appendChild(row);
}

// Grow a textarea to fit its content, between `minLines` and `maxLines` lines
// (then scroll).
function autosizeTextarea(ta, maxLines = 10, minLines = 1) {
  ta.dataset.maxLines = String(maxLines);
  ta.dataset.minLines = String(minLines);
  const apply = () => reapplyAutosize(ta);
  ta.addEventListener("input", apply);
  apply();
}

// Single autosize pass, reusable for re-running once the element is visible.
function reapplyAutosize(ta, maxLines = Number(ta.dataset.maxLines) || 10) {
  const minLines = Number(ta.dataset.minLines) || 1;
  ta.style.height = "auto";
  const style = getComputedStyle(ta);
  const lineHeight = parseFloat(style.lineHeight) || 18;
  const chrome =
    parseFloat(style.paddingTop) +
    parseFloat(style.paddingBottom) +
    parseFloat(style.borderTopWidth) +
    parseFloat(style.borderBottomWidth);
  const cap = maxLines * lineHeight;
  const floor = minLines * lineHeight + (chrome || 0);
  const wanted = Math.max(ta.scrollHeight, floor);
  ta.style.height = Math.min(wanted, cap + (chrome || 0)) + "px";
  ta.style.overflowY = ta.scrollHeight > cap ? "auto" : "hidden";
}

// Ask the default LLM (via the advisor endpoint) for a set of emoji suggestions
// that fit the advisor, and let the user pick one from a 5x5 popup grid.
async function generateAdvisorIcon(btn, row) {
  const iconInput = row.querySelector(".advisor-icon");
  const nameInput = row.querySelector(".advisor-name");
  const oldLabel = btn.textContent;
  btn.disabled = true;
  btn.textContent = "…";
  let suggestions = [];
  try {
    const response = await apiRequest("/advisor", {
      method: "POST",
      body: JSON.stringify({
        messages: [
          { role: "user", content: nameInput.value.trim() || "Advisor" },
        ],
        system_prompt:
          "Suggest 25 distinct emoji or symbol characters that could represent this advisor's purpose " +
          "or personality (for example 🧐, 💡, ⚠️, 🔧, 🗣️, ⁉️, 🎯, 🧠). Reply with exactly 25 characters, " +
          "one per line, and nothing else — no numbering, no punctuation, no text.",
        project_system_prompt: "",
        canvas_markdown: "",
      }),
    });
    const reply = (response.reply || "").trim();
    if (reply) {
      // One character per line; ignore empty lines and strip any leftover
      // numbering/punctuation so only real graphemes survive.
      suggestions = reply
        .split(/\n+/)
        .map((line) => firstGrapheme(line.trim()))
        .filter((g) => g && g !== "️");
    }
  } catch (error) {
    logError("Failed to generate icon", error);
  } finally {
    btn.disabled = false;
    btn.textContent = oldLabel;
  }

  if (suggestions.length === 0) {
    if (nameInput.value.trim()) {
      alert("No icon suggestions were generated. Please try again.");
    }
    return;
  }
  showIconPicker(suggestions, iconInput);
}

// Show a 5x5 popup dialog with the given emoji suggestions. Clicking one sets it
// as the row's icon and closes the dialog; Cancel closes it without changing.
function showIconPicker(suggestions, iconInput) {
  const dialog = document.createElement("dialog");
  dialog.className = "icon-picker-dialog";
  const cells = suggestions
    .slice(0, 25)
    .map(
      (g) =>
        `<button type="button" class="icon-picker-cell" data-icon="${escapeHtml(g)}" title="${escapeHtml(g)}">${escapeHtml(g)}</button>`,
    )
    .join("");

  dialog.innerHTML = `
    <div class="modal-header">
      <h5 class="modal-title">Choose an icon</h5>
      <button type="button" class="btn-close icon-picker-close" aria-label="Close"></button>
    </div>
    <div class="modal-body">
      <div class="icon-picker-grid">${cells}</div>
    </div>
    <div class="modal-footer">
      <button type="button" class="btn btn-sm btn-outline-secondary icon-picker-cancel">Cancel</button>
    </div>
  `;

  const close = () => {
    dialog.close();
  };
  dialog.querySelector(".icon-picker-close").addEventListener("click", close);
  dialog.querySelector(".icon-picker-cancel").addEventListener("click", close);
  dialog.querySelectorAll(".icon-picker-cell").forEach((cell) => {
    cell.addEventListener("click", () => {
      iconInput.value = cell.dataset.icon;
      dialog.close();
    });
  });
  dialog.addEventListener(
    "close",
    () => {
      dialog.remove();
    },
    { once: true },
  );

  document.body.appendChild(dialog);
  dialog.showModal();
}

// Return the first grapheme (character cluster) of a string, so multi-part
// emoji aren't split into broken code points.
function firstGrapheme(str) {
  if (typeof Intl !== "undefined" && Intl.Segmenter) {
    try {
      const seg = new Intl.Segmenter(undefined, { granularity: "grapheme" });
      return Array.from(seg.segment(str))[0]?.segment || str.slice(0, 1);
    } catch (e) {
      /* fall through to simple slicing */
    }
  }
  return str.slice(0, 1);
}

// Populate the table from an optional advisor list. Defaults to the current
// database-backed definitions. No persistence happens here.
function populateAdvisorTable(dialog, advisors = advisorDefinitions) {
  const tbody = dialog.querySelector("#advisorTableBody");
  tbody.innerHTML = "";

  for (const def of advisors) {
    appendAdvisorRow(dialog, tbody, def, false);
  }

  updateMasterAdvisorEnabled(dialog);
}

function addAdvisorRow(dialog) {
  const tbody = dialog.querySelector("#advisorTableBody");
  const def = {
    id: "",
    icon: "🔧",
    name: "",
    system_prompt: "",
    enabled: false,
  };
  appendAdvisorRow(dialog, tbody, def, true);
  updateMasterAdvisorEnabled(dialog);
}

async function saveAdvisors(dialog, projectId) {
  const rows = dialog.querySelectorAll("#advisorTableBody tr");
  const advisors = [];

  for (const row of rows) {
    const id = row.dataset.advisorId;
    const icon = row.querySelector(".advisor-icon").value.trim();
    const name = row.querySelector(".advisor-name").value.trim();
    const systemPrompt = row.querySelector(".advisor-prompt").value.trim();
    const enabled = row.querySelector(".advisor-enabled").checked;

    if (!icon || !name || !systemPrompt) {
      alert("All fields are required");
      return false;
    }

    advisors.push({ id, icon, name, system_prompt: systemPrompt, enabled });
  }

  const base = `/projects/${encodeURIComponent(projectId)}/advisors`;

  try {
    // Delete advisors not in the new list
    const currentIds = new Set(advisorDefinitions.map((a) => a.id));
    const newIds = new Set(advisors.map((a) => a.id));

    for (const id of currentIds) {
      if (!newIds.has(id)) {
        await apiRequest(`${base}/${encodeURIComponent(id)}`, {
          method: "DELETE",
        });
      }
    }

    // Save/update advisors
    for (const advisor of advisors) {
      if (currentIds.has(advisor.id)) {
        await apiRequest(`${base}/${encodeURIComponent(advisor.id)}`, {
          method: "PUT",
          body: JSON.stringify(advisor),
        });
      } else {
        await apiRequest(base, {
          method: "POST",
          body: JSON.stringify(advisor),
        });
      }
    }

    await loadAdvisors(projectId);
    renderAdvisorsBar();
    return true;
  } catch (error) {
    logError("Failed to save advisors", error);
    alert("Error saving advisors");
    return false;
  }
}

function escapeHtml(text) {
  const div = document.createElement("div");
  div.textContent = text;
  return div.innerHTML;
}
