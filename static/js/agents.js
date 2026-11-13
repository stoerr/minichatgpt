import { apiRequest } from "./api-client.js";
import { state } from "./state.js";
import { logError } from "./activity-log.js";
import { selectors } from "./selectors.js";
import { getProjectById } from "./projects.js";

let agentDefinitions = [];
const agentState = {};
let loadedProjectId = null;

// Keep only one agent message popover open at a time.
let activePopover = null;
let activeBtn = null;
let popoverClickHandler = null;
let popoverListenerTimer = null;

// The project whose agents should be shown/edited: the active conversation's
// project, falling back to the selected project. Agents are per-project, so
// without an active project there is nothing to configure.
function activeProjectId() {
  return state.conversationProjectId || state.selectedProjectId || null;
}

export async function initializeAgentsUi() {
  await loadAgents(activeProjectId());
  renderAgentsBar();
}

/**
 * (Re)load the agents for the currently active project. Returns the loaded
 * project id, or null when no project is active (agents cleared).
 */
export async function reloadAgentsForActiveProject() {
  const projectId = activeProjectId();
  if (projectId !== loadedProjectId) {
    await loadAgents(projectId);
  }
  renderAgentsBar();
  return projectId;
}

async function loadAgents(projectId) {
  agentDefinitions = [];
  // Agent state (pending/message) is per-project; discard it when the project
  // changes so no stale results leak from the previous project's agents.
  if (loadedProjectId !== projectId) {
    for (const key of Object.keys(agentState)) {
      delete agentState[key];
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
    agentDefinitions = await apiRequest(`/projects/${encodeURIComponent(projectId)}/agents?t=${Date.now()}`);
    for (const def of agentDefinitions) {
      // Preserve any in-progress pending/message state for agents we already
      // know about; only init state for newly added agents.
      if (!agentState[def.id]) {
        agentState[def.id] = { message: null, pending: false };
      }
    }
  } catch (error) {
    logError("Failed to load agents", error);
    agentDefinitions = [];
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
  if (!state.conversationId || !normalized) {
    renderAgentsBar();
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
  renderAgentsBar();
}

export function refreshAgentsBar() {
  renderAgentsBar();
}

function renderAgentsBar() {
  const bar = selectors.agentsBar;
  if (!bar) return;

  const hasConversation = !!state.conversationId;
  const projectId = activeProjectId();

  disposeActivePopover();

  bar.innerHTML = "";
  bar.classList.remove("d-none");

  // Agents are per-project: without an active project there is nothing to
  // configure, so the whole bar (including the settings button) is hidden.
  if (!projectId) {
    bar.classList.add("d-none");
    return;
  }

  // The configure button must always be reachable, even without an active
  // conversation or any agents, so users can add agents back. It sits on the
  // left, next to the agent icons.
  const settingsBtn = document.createElement("button");
  settingsBtn.type = "button";
  settingsBtn.className = "btn btn-sm btn-outline-secondary";
  settingsBtn.title = "Configure agents";
  settingsBtn.textContent = "⚙️";
  settingsBtn.addEventListener("click", openAgentEditor);
  bar.appendChild(settingsBtn);

  // Per-agent buttons are only meaningful within a conversation.
  if (hasConversation) {
    for (const def of agentDefinitions) {
      const s = agentState[def.id];
      const btn = document.createElement("button");
      btn.type = "button";

      if (!def.enabled) {
        // Switched-off agents stay visible but are clearly greyed out (no
        // colour, dimmed) and do not run automatically. The heavy greying
        // makes them read as "off", in contrast to an enabled agent that is
        // merely idle. Clicking still triggers a one-shot run.
        btn.className = "btn btn-sm btn-outline-secondary agent-off";
        btn.title = `${def.name}: switched off — click to run`;
        btn.textContent = def.icon;
        const offMark = document.createElement("span");
        offMark.className = "agent-off-mark";
        offMark.textContent = "✕";
        offMark.setAttribute("aria-hidden", "true");
        btn.appendChild(offMark);
        btn.addEventListener("click", () => runAgentManual(def));
      } else if (s.pending) {
        btn.className = "btn btn-sm btn-outline-secondary";
        btn.disabled = true;
        btn.title = `${def.name}: analyzing…`;
        btn.textContent = def.icon;
      } else if (s.message) {
        // A message exists. Only a substantial tip (>5 chars) is highlighted as
        // "active"; shorter replies keep a neutral look but still open the
        // result window on click.
        const hasTip = s.message.trim().length > 5;
        btn.className = hasTip
          ? "btn btn-sm btn-warning fw-bold"
          : "btn btn-sm btn-outline-secondary";
        btn.title = `${def.name}: click to read`;
        btn.textContent = def.icon;
        btn.addEventListener("click", () => showAgentMessage(def, btn));
      } else {
        btn.className = "btn btn-sm btn-outline-secondary";
        btn.title = def.name;
        btn.textContent = def.icon;
      }

      bar.appendChild(btn);
    }
  }

  // Per-conversation chat provider override (default = use the global setting).
  // Only meaningful inside a conversation, like the per-agent buttons.
  if (hasConversation) {
    const spacer = document.createElement("span");
    spacer.className = "agents-bar-spacer";
    bar.appendChild(spacer);

    const providerLabel = document.createElement("span");
    providerLabel.className = "agents-bar-label";
    providerLabel.textContent = "Provider";
    bar.appendChild(providerLabel);

    const providerSelect = document.createElement("select");
    providerSelect.className = "form-select form-select-sm agents-bar-provider";
    providerSelect.title = "Chat provider for this conversation (default = global setting)";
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
}

function renderMarkdownToElement(text) {
  const div = document.createElement("div");
  const hasMarked = (typeof window.marked === "function") || (window.marked && typeof window.marked.parse === "function");
  const hasPurify = window.DOMPurify && (typeof window.DOMPurify.sanitize === "function" || (window.DOMPurify.default && typeof window.DOMPurify.default.sanitize === "function"));

  if (hasMarked) {
    try {
      const rawHtml = typeof window.marked === "function" ? window.marked(text || "") : window.marked.parse(text || "");
      if (hasPurify) {
        const purify = window.DOMPurify.sanitize ? window.DOMPurify : window.DOMPurify.default;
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
  if (popoverClickHandler) {
    document.removeEventListener("click", popoverClickHandler);
    popoverClickHandler = null;
  }
  if (activePopover) {
    activePopover.dispose();
    activePopover = null;
    activeBtn = null;
  }
}

function showAgentMessage(def, btn) {
  const s = agentState[def.id];
  if (!s.message || !btn) return;

  // If this popover is already open for this button, just close it.
  if (activePopover && activeBtn === btn) {
    disposeActivePopover();
    return;
  }

  // Replace the previous popover and its outside-click listener.
  disposeActivePopover();
  activeBtn = btn;
  const contentEl = renderMarkdownToElement(s.message);
  contentEl.style.maxHeight = "60vh";
  contentEl.style.overflowY = "auto";
  contentEl.style.whiteSpace = "pre-wrap";
  contentEl.style.wordBreak = "break-word";
  activePopover = new window.bootstrap.Popover(btn, {
    title: `${def.icon} ${def.name}`,
    content: contentEl,
    trigger: "manual",
    animation: false,
    placement: "top",
    html: true,
  });
  activePopover.show();

  // The result window is much wider than Bootstrap's default popover (4x,
  // clamped to the viewport by CSS). For leftmost agent buttons that can push
  // it past the right edge of the screen, so shift it left to keep it visible.
  if (typeof activePopover._getTipElement === "function") {
    const tipEl = activePopover._getTipElement();
    const rect = tipEl.getBoundingClientRect();
    const overflow = rect.right - (window.innerWidth - 8);
    if (overflow > 0) {
      tipEl.style.left = `${Math.max(8, rect.left - overflow)}px`;
    }
  }

  // Close on click outside; keep the message so it can be viewed again
  popoverClickHandler = (e) => {
    if (!btn.contains(e.target) && !e.target.closest(".popover")) {
      disposeActivePopover();
    }
  };

  // Let the opening click finish before listening for outside clicks.
  popoverListenerTimer = setTimeout(() => {
    popoverListenerTimer = null;
    document.addEventListener("click", popoverClickHandler);
  }, 0);
}

export async function notifyAgentsOfNewMessages(messages) {
  if (!messages || messages.length < 2) return;

  const messageFilter = messages.map((m) => ({
    role: m.role || "user",
    content: m.content || "",
  }));

  await Promise.all(
    agentDefinitions.filter((def) => def.enabled).map((def) => runAgent(def, messageFilter))
  );
}

async function runAgentManual(def) {
  const s = agentState[def.id];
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

  await runAgent(def, messageFilter);
}

async function runAgent(def, messages) {
  const s = agentState[def.id];
  s.pending = true;
  renderAgentsBar();

  const project =
    getProjectById(state.conversationProjectId) ||
    getProjectById(state.selectedProjectId);

  try {
    const response = await apiRequest("/agent", {
      method: "POST",
      body: JSON.stringify({
        messages,
        system_prompt: def.system_prompt,
        project_system_prompt: project?.system_prompt || "",
        canvas_markdown: state.canvasEnabled ? state.canvasMarkdown || "" : "",
      }),
    });

    const reply = (response.reply || "").trim();
    s.message = reply && reply !== "OK" ? reply : null;
  } catch (error) {
    logError(`Agent ${def.name} failed`, error);
    s.message = null;
  } finally {
    s.pending = false;
    renderAgentsBar();
  }
}

export function resetAgents() {
  disposeActivePopover();
  for (const def of agentDefinitions) {
    agentState[def.id] = { message: null, pending: false };
  }
  renderAgentsBar();
}

async function openAgentEditor() {
  const projectId = activeProjectId();
  if (!projectId) {
    return;
  }
  // Load the latest agent state from the server before showing the editor, so
  // the checkboxes always reflect what is actually persisted (not a stale
  // in-memory copy). The settings button is disabled while this is in flight.
  try {
    await loadAgents(projectId);
    renderAgentsBar();
  } catch (error) {
    logError("Failed to load agents", error);
  }
  const modal = createEditorModal(projectId);
  document.body.appendChild(modal);
  modal.addEventListener("close", () => modal.remove(), { once: true });
  modal.showModal();
  // Recompute textarea heights now that the dialog is laid out (autosize ran
  // while it was still hidden, where scrollHeight is 0).
  requestAnimationFrame(() => {
    modal.querySelectorAll(".agent-prompt").forEach((ta) => reapplyAutosize(ta));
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
  dialog.id = "agentEditorModal";
  dialog.className = "agent-editor-modal";

  dialog.innerHTML = `
    <div class="modal-content">
      <div class="modal-header">
        <h5 class="modal-title">Configure Agents</h5>
        <button type="button" class="btn-close" data-dismiss="modal" aria-label="Close"></button>
      </div>
      <div class="modal-body">
        <table class="table table-sm">
          <thead>
            <tr>
              <th class="agent-master-cell">
                <input type="checkbox" class="form-check-input" id="masterAgentEnabled"
                  title="Toggle all agents on/off" aria-label="Toggle all agents">
              </th>
              <th>Icon</th>
              <th>Name</th>
              <th>System Prompt</th>
              <th class="agent-delete-cell"></th>
            </tr>
          </thead>
          <tbody id="agentTableBody">
          </tbody>
        </table>
        <button type="button" class="btn btn-sm btn-primary" id="addAgentBtn">+ Add Agent</button>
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
      if (await saveAgents(dialog, projectId)) {
        dialog.close();
      }
    } finally {
      saveBtn.disabled = false;
    }
  });

  const resetBtn = dialog.querySelector("#resetBtn");
  resetBtn.addEventListener("click", async () => {
    if (confirm("Reset all agents to defaults?")) {
      try {
        // Read-only: repopulate the window from the server defaults. Nothing is
        // written to the database — persistence only happens on "Save & Close".
        const defaults = await apiRequest(`/projects/${encodeURIComponent(projectId)}/agents/defaults`);
        populateAgentTable(dialog, defaults);
      } catch (error) {
        logError("Failed to load default agents", error);
        alert("Error loading default agents");
      }
    }
  });

  const addBtn = dialog.querySelector("#addAgentBtn");
  addBtn.addEventListener("click", () => addAgentRow(dialog));

  const masterAgentEnabled = dialog.querySelector("#masterAgentEnabled");
  masterAgentEnabled.addEventListener("click", () => {
    // Toggle all row checkboxes: if every agent is on, turn all off; otherwise
    // turn all on. Window-only — persistence waits for "Save & Close".
    const boxes = Array.from(dialog.querySelectorAll("#agentTableBody .agent-enabled"));
    const allOn = boxes.length > 0 && boxes.every((cb) => cb.checked);
    toggleAllEnabledCheckboxes(dialog, !allOn);
    updateMasterAgentEnabled(dialog);
  });

  populateAgentTable(dialog);

  return dialog;
}

function toggleAllEnabledCheckboxes(dialog, checked) {
  dialog.querySelectorAll("#agentTableBody .agent-enabled").forEach((cb) => {
    cb.checked = checked;
  });
}

/**
 * Keep the tri-state master checkbox in sync with the row checkboxes:
 * checked when all agents are on, unchecked+indeterminate=false when none are
 * on, and indeterminate when some are on.
 */
function updateMasterAgentEnabled(dialog) {
  const master = dialog.querySelector("#masterAgentEnabled");
  if (!master) return;
  const boxes = Array.from(dialog.querySelectorAll("#agentTableBody .agent-enabled"));
  const checked = boxes.filter((cb) => cb.checked).length;
  master.checked = boxes.length > 0 && checked === boxes.length;
  master.indeterminate = checked > 0 && checked < boxes.length;
}

// Append a row of the given agent (allowing for brand-new rows with a fresh id)
// and keep the tri-state master checkbox in sync. New rows get a unique id not
// in `agentDefinitions` so saveAgents treats them as creates rather than updates.
function appendAgentRow(dialog, tbody, def, isNew) {
  // New rows get a unique id that is not in `agentDefinitions`, so saveAgents
  // treats them as creates (POST) rather than updates (PUT).
  const row = document.createElement("tr");
  row.dataset.agentId = isNew ? "agent-" + Date.now() + "-" + Math.random().toString(36).slice(2, 8) : def.id;
  row.innerHTML = `
    <td>
      <input type="checkbox" class="form-check-input agent-enabled" ${def.enabled ? "checked" : ""} title="Enable agent">
    </td>
    <td>
      <div class="d-flex align-items-center" style="gap: 1px;">
        <input type="text" class="form-control form-control-sm agent-icon" value="${escapeHtml(def.icon)}" style="padding: 0.15rem 0.25rem;" maxlength="2" title="Icon character">
        <button type="button" class="btn btn-sm btn-outline-secondary generate-icon-btn" title="Generate icon with AI">✨</button>
      </div>
    </td>
    <td class="agent-name-cell">
      <input type="text" class="form-control form-control-sm agent-name" value="${escapeHtml(def.name)}" ${isNew ? 'placeholder="Agent name"' : ""}>
    </td>
    <td class="agent-prompt-cell">
      <textarea class="form-control form-control-sm agent-prompt" rows="2" ${isNew ? 'placeholder="System prompt..."' : ""}>${escapeHtml(def.system_prompt)}</textarea>
    </td>
    <td>
      <button type="button" class="btn btn-sm btn-danger delete-btn">✕</button>
    </td>
  `;

  row.querySelector(".delete-btn").addEventListener("click", () => {
    row.remove();
    updateMasterAgentEnabled(dialog);
  });

  row.querySelector(".generate-icon-btn").addEventListener("click", (e) =>
    generateAgentIcon(e.currentTarget, row));

  row.querySelector(".agent-enabled").addEventListener("change", () => {
    updateMasterAgentEnabled(dialog);
  });

  autosizeTextarea(row.querySelector(".agent-prompt"));

  tbody.appendChild(row);
}

// Grow a textarea to fit its content, up to `maxLines` lines (then scroll).
function autosizeTextarea(ta, maxLines = 10) {
  ta.dataset.maxLines = String(maxLines);
  const apply = () => reapplyAutosize(ta);
  ta.addEventListener("input", apply);
  apply();
}

// Single autosize pass, reusable for re-running once the element is visible.
function reapplyAutosize(ta, maxLines = Number(ta.dataset.maxLines) || 10) {
  ta.style.height = "auto";
  const lineHeight = parseFloat(getComputedStyle(ta).lineHeight) || 18;
  const cap = maxLines * lineHeight;
  ta.style.height = Math.min(ta.scrollHeight, cap) + "px";
  ta.style.overflowY = ta.scrollHeight > cap ? "auto" : "hidden";
}

// Ask the default LLM (via the agent endpoint) for a single emoji character
// that fits the agent, and put it into the row's icon input.
async function generateAgentIcon(btn, row) {
  const iconInput = row.querySelector(".agent-icon");
  const nameInput = row.querySelector(".agent-name");
  const oldLabel = btn.textContent;
  btn.disabled = true;
  btn.textContent = "…";
  try {
    const response = await apiRequest("/agent", {
      method: "POST",
      body: JSON.stringify({
        messages: [{ role: "user", content: nameInput.value.trim() || "Agent" }],
        system_prompt:
          "Pick a single emoji or symbol character (for example 🧐, 💡, ⚠️, 🔧, 🗣️, ⁉️) " +
          "that best represents the given agent's purpose. Reply with exactly that one " +
          "character and nothing else.",
        project_system_prompt: "",
        canvas_markdown: "",
      }),
    });
    const reply = (response.reply || "").trim();
    if (reply) {
      iconInput.value = firstGrapheme(reply);
    }
  } catch (error) {
    logError("Failed to generate icon", error);
  } finally {
    btn.disabled = false;
    btn.textContent = oldLabel;
  }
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

// Populate the table from an optional agent list. Defaults to the current
// database-backed definitions. No persistence happens here.
function populateAgentTable(dialog, agents = agentDefinitions) {
  const tbody = dialog.querySelector("#agentTableBody");
  tbody.innerHTML = "";

  for (const def of agents) {
    appendAgentRow(dialog, tbody, def, false);
  }

  updateMasterAgentEnabled(dialog);
}

function addAgentRow(dialog) {
  const tbody = dialog.querySelector("#agentTableBody");
  const def = { id: "", icon: "🔧", name: "", system_prompt: "", enabled: false };
  appendAgentRow(dialog, tbody, def, true);
  updateMasterAgentEnabled(dialog);
}

async function saveAgents(dialog, projectId) {
  const rows = dialog.querySelectorAll("#agentTableBody tr");
  const agents = [];

  for (const row of rows) {
    const id = row.dataset.agentId;
    const icon = row.querySelector(".agent-icon").value.trim();
    const name = row.querySelector(".agent-name").value.trim();
    const systemPrompt = row.querySelector(".agent-prompt").value.trim();
    const enabled = row.querySelector(".agent-enabled").checked;

    if (!icon || !name || !systemPrompt) {
      alert("All fields are required");
      return false;
    }

    agents.push({ id, icon, name, system_prompt: systemPrompt, enabled });
  }

  const base = `/projects/${encodeURIComponent(projectId)}/agents`;

  try {
    // Delete agents not in the new list
    const currentIds = new Set(agentDefinitions.map((a) => a.id));
    const newIds = new Set(agents.map((a) => a.id));

    for (const id of currentIds) {
      if (!newIds.has(id)) {
        await apiRequest(`${base}/${encodeURIComponent(id)}`, { method: "DELETE" });
      }
    }

    // Save/update agents
    for (const agent of agents) {
      if (currentIds.has(agent.id)) {
        await apiRequest(`${base}/${encodeURIComponent(agent.id)}`, {
          method: "PUT",
          body: JSON.stringify(agent),
        });
      } else {
        await apiRequest(base, {
          method: "POST",
          body: JSON.stringify(agent),
        });
      }
    }

    await loadAgents(projectId);
    renderAgentsBar();
    return true;
  } catch (error) {
    logError("Failed to save agents", error);
    alert("Error saving agents");
    return false;
  }
}

function escapeHtml(text) {
  const div = document.createElement("div");
  div.textContent = text;
  return div.innerHTML;
}
