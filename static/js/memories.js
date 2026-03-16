import { apiRequest } from "./api-client.js";
import { alertAndLogError, logEvent } from "./activity-log.js";
import { modalRefs, selectors } from "./selectors.js";
import { state } from "./state.js";
import { escapeHtml } from "./utils.js";

const TEMP_MEMORY_PREFIX = "temp-memory-";

let scopeValue = "global";
let rows = [];
let countsByScope = new Map();

function getMemoriesModal() {
  if (!selectors.memoriesModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.memories) {
    modalRefs.memories = new window.bootstrap.Modal(selectors.memoriesModal);
  }
  return modalRefs.memories;
}

function buildScopeOptions() {
  const globalCount = countsByScope.get("global") ?? 0;
  const options = [`<option value="global">Global (${globalCount})</option>`];
  for (const project of state.projects) {
    const count = countsByScope.get(`project:${project.id}`) ?? 0;
    options.push(`<option value="project:${escapeHtml(project.id)}">${escapeHtml(project.name)} (${count})</option>`);
  }
  return options.join("");
}

function normalizeScopeSelection(value) {
  const normalized = (value || "global").trim();
  if (normalized === "global") {
    return { scope: "global", projectId: null };
  }
  if (normalized.startsWith("project:")) {
    const projectId = normalized.slice("project:".length);
    return { scope: "project", projectId: projectId || null };
  }
  return { scope: "global", projectId: null };
}

function renderEmptyState(message) {
  if (!selectors.memoriesList) return;
  selectors.memoriesList.innerHTML = `<div class="text-muted">${escapeHtml(message)}</div>`;
}

function renderRows() {
  if (!selectors.memoriesList) {
    return;
  }
  if (!rows.length) {
    renderEmptyState("No memories in this scope.");
    return;
  }
  selectors.memoriesList.innerHTML = "";
  rows.forEach((memory) => {
    const item = document.createElement("div");
    item.className = "memory-manager-row";
    const updatedText = memory.updated_at ? new Date(memory.updated_at).toLocaleString() : "Unsaved";
    const scopeLabel = memory.scope === "project" ? (memory.project_name || memory.project_id || "Project") : "Global";
    item.innerHTML = `
      <div class="memory-manager-grid">
        <div class="memory-cell">
          <textarea class="form-control form-control-sm memory-key-textarea" rows="2" placeholder="Short key / summary">${escapeHtml(memory.summary || "")}</textarea>
          <div class="small text-muted mt-1">${escapeHtml(scopeLabel)} · Updated ${escapeHtml(updatedText)}</div>
        </div>
        <div class="memory-cell">
          <textarea class="form-control form-control-sm memory-content-textarea" rows="5" placeholder="Memory text">${escapeHtml(memory.content || "")}</textarea>
        </div>
        <div class="memory-actions">
          <button type="button" class="btn btn-sm btn-primary" data-role="save">Save</button>
          <button type="button" class="btn btn-sm btn-outline-danger" data-role="delete">Delete</button>
        </div>
      </div>
    `;
    const keyTextarea = item.querySelector(".memory-key-textarea");
    const contentTextarea = item.querySelector(".memory-content-textarea");
    const saveBtn = item.querySelector('[data-role="save"]');
    const deleteBtn = item.querySelector('[data-role="delete"]');
    saveBtn.addEventListener("click", () => saveMemory(memory.id, keyTextarea.value, contentTextarea.value, saveBtn));
    deleteBtn.addEventListener("click", () => deleteMemory(memory.id));
    selectors.memoriesList.appendChild(item);
  });
}

async function loadMemories() {
  const { scope, projectId } = normalizeScopeSelection(scopeValue);
  try {
    const params = new URLSearchParams({ scope });
    if (projectId) {
      params.set("projectId", projectId);
    }
    const data = await apiRequest(`/memories?${params.toString()}`);
    rows = Array.isArray(data) ? data.slice() : [];
    renderRows();
  } catch (error) {
    rows = [];
    renderEmptyState("Unable to load memories.");
    alertAndLogError(error, "Failed to load memories");
  }
}

async function refreshScopeCounts() {
  const requests = [
    apiRequest("/memories?scope=global").then((data) => ["global", Array.isArray(data) ? data.length : 0]),
  ];
  for (const project of state.projects) {
    const encodedProjectId = encodeURIComponent(project.id);
    requests.push(
      apiRequest(`/memories?scope=project&projectId=${encodedProjectId}`)
        .then((data) => [`project:${project.id}`, Array.isArray(data) ? data.length : 0])
    );
  }
  try {
    const counts = await Promise.all(requests);
    countsByScope = new Map(counts);
  } catch (error) {
    countsByScope = new Map();
    alertAndLogError(error, "Failed to load memory counts");
  }
}

async function saveMemory(memoryId, summary, content, button) {
  const isNew = memoryId.startsWith(TEMP_MEMORY_PREFIX);
  const { scope, projectId } = normalizeScopeSelection(scopeValue);
  if (button) {
    button.disabled = true;
  }
  try {
    if (isNew) {
      await apiRequest("/memories", {
        method: "POST",
        body: JSON.stringify({
          scope,
          project_id: projectId,
          summary,
          content,
        }),
      });
      logEvent("Memory created.", "success");
    } else {
      await apiRequest(`/memories/${memoryId}`, {
        method: "PUT",
        body: JSON.stringify({
          summary,
          content,
        }),
      });
      logEvent("Memory updated.", "success");
    }
    await refreshScopeCounts();
    syncScopeSelect();
    await loadMemories();
  } catch (error) {
    alertAndLogError(error, `Failed to ${isNew ? "create" : "update"} memory`);
  } finally {
    if (button) {
      button.disabled = false;
    }
  }
}

async function deleteMemory(memoryId) {
  if (memoryId.startsWith(TEMP_MEMORY_PREFIX)) {
    rows = rows.filter((row) => row.id !== memoryId);
    renderRows();
    return;
  }
  if (!window.confirm("Delete this memory permanently?")) {
    return;
  }
  try {
    await apiRequest(`/memories/${memoryId}`, { method: "DELETE" });
    rows = rows.filter((row) => row.id !== memoryId);
    await refreshScopeCounts();
    syncScopeSelect();
    renderRows();
    logEvent("Memory deleted.", "success");
  } catch (error) {
    alertAndLogError(error, "Failed to delete memory");
  }
}

function addNewMemoryRow() {
  const { scope, projectId } = normalizeScopeSelection(scopeValue);
  const project = projectId ? state.projects.find((entry) => entry.id === projectId) : null;
  rows.unshift({
    id: `${TEMP_MEMORY_PREFIX}${Date.now()}`,
    scope,
    project_id: projectId,
    project_name: project?.name || null,
    summary: "",
    content: "",
    updated_at: null,
  });
  renderRows();
}

function syncScopeSelect() {
  if (!selectors.memoriesScopeSelect) {
    return;
  }
  selectors.memoriesScopeSelect.innerHTML = buildScopeOptions();
  if (![...selectors.memoriesScopeSelect.options].some((option) => option.value === scopeValue)) {
    scopeValue = state.selectedProjectId ? `project:${state.selectedProjectId}` : "global";
  }
  selectors.memoriesScopeSelect.value = scopeValue;
}

export function initializeMemoriesUi() {
  scopeValue = state.selectedProjectId ? `project:${state.selectedProjectId}` : "global";
  countsByScope = new Map();
  syncScopeSelect();
}

export function registerMemoriesEvents() {
  const modal = getMemoriesModal();
  selectors.memoriesBtn?.addEventListener("click", async () => {
    await refreshScopeCounts();
    syncScopeSelect();
    modal?.show();
    await loadMemories();
  });
  selectors.memoriesScopeSelect?.addEventListener("change", async (event) => {
    scopeValue = event.target.value || "global";
    await loadMemories();
  });
  selectors.newMemoryBtn?.addEventListener("click", () => {
    addNewMemoryRow();
  });
}
