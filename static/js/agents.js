import { apiRequest } from "./api-client.js";
import { state } from "./state.js";
import { logError } from "./activity-log.js";
import { selectors } from "./selectors.js";

let agentDefinitions = [];
const agentState = {};

export async function initializeAgentsUi() {
  await loadAgents();
  renderAgentsBar();
}

async function loadAgents() {
  try {
    agentDefinitions = await apiRequest("/agents");
    for (const def of agentDefinitions) {
      agentState[def.id] = { message: null, pending: false, popoverInstance: null };
    }
  } catch (error) {
    logError("Failed to load agents", error);
    agentDefinitions = [];
  }
}

function renderAgentsBar() {
  const bar = selectors.agentsBar;
  if (!bar) return;

  const hasConversation = !!state.conversationId;

  // Dispose any existing popovers before clearing HTML
  for (const def of agentDefinitions) {
    const s = agentState[def.id];
    if (s.popoverInstance) {
      s.popoverInstance.dispose();
      s.popoverInstance = null;
    }
  }

  bar.innerHTML = "";
  bar.classList.remove("d-none");

  // Per-agent buttons are only meaningful within a conversation.
  if (hasConversation) {
    for (const def of agentDefinitions) {
      const s = agentState[def.id];
      const btn = document.createElement("button");
      btn.type = "button";

      if (s.pending) {
        btn.className = "btn btn-sm btn-outline-secondary";
        btn.disabled = true;
        btn.title = `${def.name}: analyzing…`;
        btn.textContent = def.icon;
      } else if (s.message) {
        btn.className = "btn btn-sm btn-warning fw-bold";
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

  // The configure button must always be reachable, even without an active
  // conversation or any agents, so users can add agents back.
  const settingsBtn = document.createElement("button");
  settingsBtn.type = "button";
  settingsBtn.className = "btn btn-sm btn-outline-secondary";
  settingsBtn.title = "Configure agents";
  settingsBtn.textContent = "⚙️";
  settingsBtn.addEventListener("click", openAgentEditor);
  bar.appendChild(settingsBtn);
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

function showAgentMessage(def, btn) {
  const s = agentState[def.id];
  if (!s.message || !btn) return;

  // Dispose any existing popover
  if (s.popoverInstance) {
    s.popoverInstance.dispose();
  }

  // Render agent response as markdown in a scrollable container
  const contentEl = renderMarkdownToElement(s.message);
  contentEl.style.maxHeight = "60vh";
  contentEl.style.overflowY = "auto";
  contentEl.style.whiteSpace = "pre-wrap";
  contentEl.style.wordBreak = "break-word";

  // Create Bootstrap Popover
  s.popoverInstance = new window.bootstrap.Popover(btn, {
    title: `${def.icon} ${def.name}`,
    content: "",
    trigger: "manual",
    placement: "top",
    html: true,
  });
  s.popoverInstance.show();

  // Inject rendered markdown into the popover body. The popover element is only
  // created once show() has run, so we must query the tip afterwards.
  const body = s.popoverInstance.getTipElement().querySelector(".popover-body");
  body.appendChild(contentEl);

  // Close on click outside
  const closePopover = () => {
    if (s.popoverInstance) {
      s.popoverInstance.hide();
      s.popoverInstance.dispose();
      s.popoverInstance = null;
    }
    s.message = null;
    renderAgentsBar();
    document.removeEventListener("click", clickHandler);
  };

  const clickHandler = (e) => {
    // Close if click is outside the popover and button
    if (!btn.contains(e.target) && !e.target.closest(".popover")) {
      closePopover();
    }
  };

  // Attach click handler with small delay to avoid immediate re-trigger
  setTimeout(() => document.addEventListener("click", clickHandler), 100);
}

export async function notifyAgentsOfNewMessages(messages) {
  if (!messages || messages.length < 2) return;

  const messageFilter = messages.map((m) => ({
    role: m.role || "user",
    content: m.content || "",
  }));

  await Promise.all(agentDefinitions.map((def) => runAgent(def, messageFilter)));
}

async function runAgent(def, messages) {
  const s = agentState[def.id];
  s.pending = true;
  renderAgentsBar();

  try {
    const response = await apiRequest("/agent", {
      method: "POST",
      body: JSON.stringify({
        messages,
        system_prompt: def.system_prompt,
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
  for (const def of agentDefinitions) {
    const s = agentState[def.id];
    if (s.popoverInstance) {
      s.popoverInstance.dispose();
      s.popoverInstance = null;
    }
    agentState[def.id] = { message: null, pending: false, popoverInstance: null };
  }
  renderAgentsBar();
}

function openAgentEditor() {
  const modal = createEditorModal();
  document.body.appendChild(modal);
  modal.showModal();
}

function createEditorModal() {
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
              <th>Icon</th>
              <th>Name</th>
              <th>System Prompt</th>
              <th></th>
            </tr>
          </thead>
          <tbody id="agentTableBody">
          </tbody>
        </table>
        <button type="button" class="btn btn-sm btn-primary" id="addAgentBtn">+ Add Agent</button>
      </div>
      <div class="modal-footer">
        <button type="button" class="btn btn-sm btn-secondary" id="resetBtn">Reset Defaults</button>
        <button type="button" class="btn btn-sm btn-primary" id="saveBtn">Save & Close</button>
      </div>
    </div>
  `;

  const closeBtn = dialog.querySelector(".btn-close");
  closeBtn.addEventListener("click", () => dialog.close());

  const saveBtn = dialog.querySelector("#saveBtn");
  saveBtn.addEventListener("click", async () => {
    await saveAgents();
    dialog.close();
  });

  const resetBtn = dialog.querySelector("#resetBtn");
  resetBtn.addEventListener("click", async () => {
    if (confirm("Reset all agents to defaults?")) {
      try {
        await apiRequest("/agents/reset-to-defaults", { method: "POST" });
        await loadAgents();
        renderAgentsBar();
        populateAgentTable(dialog);
      } catch (error) {
        logError("Failed to reset agents", error);
        alert("Error resetting agents");
      }
    }
  });

  const addBtn = dialog.querySelector("#addAgentBtn");
  addBtn.addEventListener("click", () => addAgentRow(dialog));

  populateAgentTable(dialog);

  return dialog;
}

function populateAgentTable(dialog) {
  const tbody = dialog.querySelector("#agentTableBody");
  tbody.innerHTML = "";

  for (const def of agentDefinitions) {
    const row = document.createElement("tr");
    row.dataset.agentId = def.id;
    row.innerHTML = `
      <td>
        <input type="text" class="form-control form-control-sm agent-icon" value="${escapeHtml(def.icon)}" style="width: 60px;" maxlength="2">
      </td>
      <td>
        <input type="text" class="form-control form-control-sm agent-name" value="${escapeHtml(def.name)}">
      </td>
      <td>
        <textarea class="form-control form-control-sm agent-prompt" rows="2">${escapeHtml(def.system_prompt)}</textarea>
      </td>
      <td>
        <button type="button" class="btn btn-sm btn-danger delete-btn">Delete</button>
      </td>
    `;

    const deleteBtn = row.querySelector(".delete-btn");
    deleteBtn.addEventListener("click", () => {
      row.remove();
    });

    tbody.appendChild(row);
  }
}

function addAgentRow(dialog) {
  const tbody = dialog.querySelector("#agentTableBody");
  const newId = "agent-" + Date.now();
  const row = document.createElement("tr");
  row.dataset.agentId = newId;
  row.innerHTML = `
    <td>
      <input type="text" class="form-control form-control-sm agent-icon" value="" style="width: 60px;" maxlength="2" placeholder="🔧">
    </td>
    <td>
      <input type="text" class="form-control form-control-sm agent-name" value="" placeholder="Agent name">
    </td>
    <td>
      <textarea class="form-control form-control-sm agent-prompt" rows="2" placeholder="System prompt..."></textarea>
    </td>
    <td>
      <button type="button" class="btn btn-sm btn-danger delete-btn">Delete</button>
    </td>
  `;

  const deleteBtn = row.querySelector(".delete-btn");
  deleteBtn.addEventListener("click", () => {
    row.remove();
  });

  tbody.appendChild(row);
}

async function saveAgents() {
  const dialog = document.getElementById("agentEditorModal");
  const rows = dialog.querySelectorAll("#agentTableBody tr");
  const agents = [];

  for (const row of rows) {
    const id = row.dataset.agentId;
    const icon = row.querySelector(".agent-icon").value.trim();
    const name = row.querySelector(".agent-name").value.trim();
    const systemPrompt = row.querySelector(".agent-prompt").value.trim();

    if (!icon || !name || !systemPrompt) {
      alert("All fields are required");
      return;
    }

    agents.push({ id, icon, name, system_prompt: systemPrompt });
  }

  try {
    // Delete agents not in the new list
    const currentIds = new Set(agentDefinitions.map((a) => a.id));
    const newIds = new Set(agents.map((a) => a.id));

    for (const id of currentIds) {
      if (!newIds.has(id)) {
        await apiRequest(`/agents/${id}`, { method: "DELETE" });
      }
    }

    // Save/update agents
    for (const agent of agents) {
      if (currentIds.has(agent.id)) {
        await apiRequest(`/agents/${agent.id}`, {
          method: "PUT",
          body: JSON.stringify(agent),
        });
      } else {
        await apiRequest("/agents", {
          method: "POST",
          body: JSON.stringify(agent),
        });
      }
    }

    await loadAgents();
    renderAgentsBar();
  } catch (error) {
    logError("Failed to save agents", error);
    alert("Error saving agents");
  }
}

function escapeHtml(text) {
  const div = document.createElement("div");
  div.textContent = text;
  return div.innerHTML;
}
