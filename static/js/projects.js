import { apiRequest } from "./api-client.js";
import { alertAndLogError, logError, logEvent } from "./activity-log.js";
import { modalRefs, selectors } from "./selectors.js";
import { state } from "./state.js";
import { escapeHtml, formatBytes, truncateContent } from "./utils.js";
import { updateUrl } from "./router.js";
import { setupMaximizeEditor } from "./maximize-editor.js";
import { markdownToSafeHtml } from "./chat.js";
import { refreshAdvisorsBar } from "./advisors.js";

let projectSelectionHandler = null;
let workspaceRefreshHandler = null;
let conversationClearedHandler = null;

export function setProjectSelectionHandler(handler) {
  projectSelectionHandler = typeof handler === "function" ? handler : null;
}

export function setWorkspaceRefreshHandler(handler) {
  workspaceRefreshHandler = typeof handler === "function" ? handler : null;
}

export function setConversationClearedHandler(handler) {
  conversationClearedHandler = typeof handler === "function" ? handler : null;
}

export function getProjectById(projectId) {
  if (!projectId) return null;
  return state.projects.find((proj) => proj.id === projectId) || null;
}

export function updateSelectedProjectLabel() {
  const label = selectors.selectedProjectLabel;
  if (!label) return;
  const project = getProjectById(state.selectedProjectId);
  if (project) {
    label.textContent = `Project: ${project.name}`;
  } else {
    label.textContent = "Select a project";
  }
}

export function updateConversationProjectLabel() {
  const label = selectors.conversationProjectLabel;
  if (!label) return;
  const project = getProjectById(state.conversationProjectId) || getProjectById(state.selectedProjectId);
  if (project) {
    label.textContent = `Project: ${project.name}`;
  } else {
    label.textContent = "No project";
  }
}

export function showConversationView() {
  selectors.projectHeader?.classList.add("d-none");
  selectors.conversationHeader?.classList.remove("d-none");
  selectors.projectView?.classList.add("d-none");
  selectors.conversationView?.classList.remove("d-none");
  selectors.conversationFooter?.classList.remove("d-none");
  state.activeProjectId = null;
  updateProjectDeleteButton(null);
  updateConversationProjectLabel();
  refreshAdvisorsBar();
}

export function showProjectView(projectId) {
  const project = getProjectById(projectId);
  if (!project) {
    if (selectors.projectViewHint) {
      selectors.projectViewHint.textContent = "Select a project to edit its details.";
    }
    updateProjectDeleteButton(null);
    return;
  }
  state.activeProjectId = projectId;
  selectors.projectHeader?.classList.remove("d-none");
  selectors.conversationHeader?.classList.add("d-none");
  selectors.projectView?.classList.remove("d-none");
  selectors.conversationView?.classList.add("d-none");
  selectors.conversationFooter?.classList.add("d-none");
  populateProjectForm(project);
  selectors.projectHeaderTitle.textContent = project.name;
  selectors.projectHeaderMeta.textContent = `Updated ${new Date(project.updated_at).toLocaleString()}`;
  if (selectors.projectViewHint) {
    selectors.projectViewHint.textContent = "Update the project details below.";
  }
  updateProjectDeleteButton(project);
  refreshAdvisorsBar();
  renderDocumentList(projectId);
  loadDocumentsForProject(projectId);
}

async function saveProjectName(project, name) {
  const updated = await apiRequest(`/projects/${project.id}`, {
    method: "PUT",
    body: JSON.stringify({ name, description: project.description, notes: project.notes, system_prompt: project.system_prompt }),
  });
  const index = state.projects.findIndex((proj) => proj.id === updated.id);
  if (index >= 0) {
    state.projects[index] = updated;
  }
  renderProjectList(state.projects);
  updateSelectedProjectLabel();
  updateConversationProjectLabel();
  showProjectView(updated.id);
  selectors.projectHeaderTitle.textContent = updated.name;
  logEvent(`Project renamed to "${updated.name}".`, "success");
}

async function renameProject() {
  if (!state.activeProjectId) {
    alert("Select a project to rename first.");
    return;
  }
  const project = getProjectById(state.activeProjectId);
  if (!project) {
    alert("Project not found.");
    return;
  }
  const desired = prompt("New project name", project.name);
  if (!desired) return;
  const name = desired.trim();
  if (!name) {
    alert("Project name cannot be empty.");
    return;
  }
  try {
    await saveProjectName(project, name);
  } catch (error) {
    alertAndLogError(error, "Failed to rename project");
  }
}

// Click on the project title turns it into an input in place: Enter saves, Esc or blur cancels.
function startInlineProjectRename() {
  const title = selectors.projectHeaderTitle;
  const project = getProjectById(state.activeProjectId);
  if (!title || !project || title.querySelector("input")) return;

  const input = document.createElement("input");
  input.type = "text";
  input.className = "form-control form-control-sm";
  input.value = project.name;
  input.maxLength = 200;
  input.setAttribute("aria-label", "Project name");
  title.textContent = "";
  title.appendChild(input);
  input.focus();
  input.select();

  let finished = false;
  const cancel = () => {
    if (finished) return;
    finished = true;
    title.textContent = project.name;
  };
  const save = async () => {
    if (finished) return;
    const name = input.value.trim();
    if (!name || name === project.name) {
      cancel();
      return;
    }
    finished = true;
    try {
      await saveProjectName(project, name);
    } catch (error) {
      title.textContent = project.name;
      alertAndLogError(error, "Failed to rename project");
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

function populateProjectForm(project) {
  selectors.projectNameInput.value = project?.name || "";
  selectors.projectDescriptionInput.value = project?.description || "";
  selectors.projectNotesInput.value = project?.notes || "";
  selectors.projectPromptInput.value = project?.system_prompt || "";
  renderProjectPromptView();
  if (!project) {
    if (selectors.projectViewHint) {
      selectors.projectViewHint.textContent = "Select a project to edit its details.";
    }
  }
}

export function clearProjectForm() {
  selectors.projectNameInput.value = "";
  selectors.projectDescriptionInput.value = "";
  selectors.projectNotesInput.value = "";
  selectors.projectPromptInput.value = "";
  renderProjectPromptView();
  if (selectors.projectViewHint) {
    selectors.projectViewHint.textContent = "Select a project to edit its details.";
  }
  renderDocumentList(null);
  updateProjectDeleteButton(null);
}

function getDocumentPreviewModal() {
  if (!selectors.documentPreviewModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.documentPreview) {
    modalRefs.documentPreview = new window.bootstrap.Modal(selectors.documentPreviewModal);
  }
  return modalRefs.documentPreview;
}

function getDocumentChunksModal() {
  if (!selectors.documentChunksModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.documentChunks) {
    modalRefs.documentChunks = new window.bootstrap.Modal(selectors.documentChunksModal);
  }
  return modalRefs.documentChunks;
}

function updateProjectDeleteButton(project) {
  const button = selectors.deleteProjectBtn;
  const copyButton = selectors.copyProjectIdBtn;
  if (!button) return;
  if (!project || project.is_default) {
    button.disabled = true;
    button.title = project && project.is_default ? "Default project cannot be deleted." : "Select a project to delete.";
  } else {
    button.disabled = false;
    button.title = "";
  }
  if (copyButton) {
    copyButton.disabled = !project;
    copyButton.title = project ? `Copy project ID (${project.id})` : "Select a project first.";
  }
}

export async function copyProjectId() {
  const project =
    getProjectById(state.activeProjectId) ||
    getProjectById(state.selectedProjectId) ||
    getProjectById(state.conversationProjectId);
  if (!project) {
    alert("Select a project first.");
    return;
  }
  try {
    const text = project.id;
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text);
    } else {
      const temp = document.createElement("textarea");
      temp.value = text;
      temp.style.position = "fixed";
      temp.style.opacity = "0";
      document.body.appendChild(temp);
      temp.select();
      document.execCommand("copy");
      document.body.removeChild(temp);
    }
    alert(`Project ID copied:\n${text}`);
  } catch (error) {
    alertAndLogError(error, "Failed to copy project ID");
  }
}

async function ensureDocumentChunks(doc) {
  const cached = state.documentChunksByDocument.get(doc.id);
  if (cached) {
    return cached;
  }
  const chunks = await apiRequest(
    `/projects/${encodeURIComponent(doc.project_id)}/documents/${encodeURIComponent(doc.id)}/chunks`
  );
  state.documentChunksByDocument.set(doc.id, chunks);
  return chunks;
}

function renderChunkPreviews(container, chunks = []) {
  container.innerHTML = "";
  if (!chunks.length) {
    container.innerHTML = '<div class="text-muted small">No chunks available.</div>';
    return;
  }
  chunks.forEach((chunk, index) => {
    const card = document.createElement("div");
    card.className = "chunk-preview";
    const heading = chunk.heading || `Chunk ${index + 1}`;
    const snippet = truncateContent(chunk.content || "", 1200);
    card.innerHTML = `
      <div class="fw-semibold mb-1">${escapeHtml(heading)}</div>
      <div class="text-muted small mb-2">${escapeHtml(chunk.summary || "No summary available.")}</div>
      <pre class="small mb-0">${escapeHtml(snippet)}</pre>
    `;
    container.appendChild(card);
  });
}

function showChunkModal(doc, chunks) {
  if (selectors.documentChunksTitle) {
    selectors.documentChunksTitle.textContent = `${doc.name} · chunks`;
  }
  if (selectors.documentChunksBody) {
    renderChunkPreviews(selectors.documentChunksBody, chunks);
  }
  const modal = getDocumentChunksModal();
  if (modal) {
    modal.show();
  }
}

function renderDocumentList(projectId) {
  if (!selectors.documentList) return;
  selectors.documentList.innerHTML = "";
  if (!projectId) {
    selectors.documentList.innerHTML = '<li class="list-group-item text-muted">Select a project.</li>';
    return;
  }
  const documents = state.documentsByProject.get(projectId) || [];
  if (!documents.length) {
    selectors.documentList.innerHTML = '<li class="list-group-item text-muted">No documents yet.</li>';
    return;
  }
  documents.forEach((doc) => {
    const item = document.createElement("li");
    item.className = "list-group-item d-flex flex-column gap-2";
    const meta = `${escapeHtml(doc.original_filename)} · ${formatBytes(doc.size)}`;
    const updated = new Date(doc.updated_at).toLocaleString();
    const header = document.createElement("div");
    header.className = "d-flex justify-content-between align-items-start gap-2 flex-wrap";
    header.innerHTML = `
      <div class="fw-semibold d-flex flex-column">
        <span>${escapeHtml(doc.name)}</span>
        <small class="text-muted">${meta}</small>
      </div>
      <div class="d-flex gap-2 flex-wrap align-items-center">
        <button class="btn btn-sm btn-outline-secondary" data-role="preview">Preview</button>
        <button class="btn btn-sm btn-outline-secondary" data-role="chunks">Chunks</button>
        <button class="btn btn-sm btn-outline-danger" data-role="delete">Delete</button>
        <small class="text-muted">${updated}</small>
      </div>
    `;
    const previewBtn = header.querySelector('[data-role="preview"]');
    previewBtn.addEventListener("click", (event) => {
      event.stopPropagation();
      previewDocument(doc.project_id, doc.id);
    });
    const deleteBtn = header.querySelector('[data-role="delete"]');
    deleteBtn.addEventListener("click", (event) => {
      event.stopPropagation();
      handleDocumentDelete(doc.project_id, doc.id);
    });
    const chunkBtn = header.querySelector('[data-role="chunks"]');
    chunkBtn.addEventListener("click", async (event) => {
      event.stopPropagation();
      chunkBtn.disabled = true;
      chunkBtn.textContent = "Loading...";
      try {
        const chunks = await ensureDocumentChunks(doc);
        showChunkModal(doc, chunks);
      } catch (error) {
        alertAndLogError(error, "Unable to load document chunks");
      } finally {
        chunkBtn.disabled = false;
        chunkBtn.textContent = "Chunks";
      }
    });
    item.appendChild(header);

    const summaryDiv = document.createElement("div");
    summaryDiv.className = "text-muted small";
    summaryDiv.textContent = doc.summary || "No description yet.";
    item.appendChild(summaryDiv);

    selectors.documentList.appendChild(item);
  });
}

export async function loadDocumentsForProject(projectId) {
  if (!projectId) {
    return;
  }
  try {
    const docs = await apiRequest(`/projects/${encodeURIComponent(projectId)}/documents`);
    state.documentsByProject.set(projectId, docs);
    docs.forEach((doc) => {
      if (!doc.summary) {
        doc.summary = "";
      }
    });
    if (state.activeProjectId === projectId) {
      renderDocumentList(projectId);
    }
  } catch (error) {
    console.error(error);
    logError("Failed to load documents", error);
  }
}

export async function handleDocumentUpload() {
  if (!state.activeProjectId) {
    alert("Select a project to upload documents.");
    return;
  }
  if (state.documentUploadInFlight) {
    return;
  }
  const fileInput = selectors.documentFileInput;
  if (!fileInput || !fileInput.files?.length) {
    alert("Choose a text or Markdown file first.");
    return;
  }
  const documentFile = fileInput.files[0];
  const fileLabel = `${documentFile.name} (${formatBytes(documentFile.size)})`;
  logEvent(`Uploading document ${fileLabel}`);
  const formData = new FormData();
  formData.append("file", documentFile);
  state.documentUploadInFlight = true;
  if (selectors.uploadDocumentBtn) {
    selectors.uploadDocumentBtn.classList.add("disabled");
    selectors.uploadDocumentBtn.textContent = "Uploading...";
  }
  try {
    await apiRequest(`/projects/${encodeURIComponent(state.activeProjectId)}/documents`, {
      method: "POST",
      body: formData,
    });
    fileInput.value = "";
    await loadDocumentsForProject(state.activeProjectId);
    logEvent(`Document uploaded successfully: ${documentFile.name}`, "success");
  } catch (error) {
    alertAndLogError(error, `Document upload failed for ${documentFile.name}`);
  } finally {
    state.documentUploadInFlight = false;
    if (selectors.uploadDocumentBtn) {
      selectors.uploadDocumentBtn.classList.remove("disabled");
      selectors.uploadDocumentBtn.textContent = "Upload";
    }
  }
}

async function handleDocumentDelete(projectId, documentId) {
  if (!projectId || !documentId) {
    return;
  }
  const confirmed = confirm("Delete this document from the project store?");
  if (!confirmed) {
    return;
  }
  try {
    await apiRequest(`/projects/${encodeURIComponent(projectId)}/documents/${encodeURIComponent(documentId)}`, {
      method: "DELETE",
    });
    state.documentChunksByDocument.delete(documentId);
    await loadDocumentsForProject(projectId);
  } catch (error) {
    alertAndLogError(error, "Failed to delete document");
  }
}

async function previewDocument(projectId, documentId) {
  try {
    const detail = await apiRequest(`/projects/${encodeURIComponent(projectId)}/documents/${encodeURIComponent(documentId)}`);
    if (selectors.documentPreviewTitle) {
      selectors.documentPreviewTitle.textContent = detail.name || "Document";
    }
    if (selectors.documentPreviewContent) {
      selectors.documentPreviewContent.textContent = detail.content || "[Empty document]";
    }
    const modal = getDocumentPreviewModal();
    if (modal) {
      modal.show();
    } else {
      alert(detail.content || "[Empty document]");
    }
  } catch (error) {
    alertAndLogError(error, "Failed to load document preview");
  }
}

export function renderProjectList(projects = []) {
  selectors.projectList.innerHTML = "";
  if (!projects.length) {
    selectors.projectList.innerHTML = '<div class="text-muted">No projects yet.</div>';
    clearProjectForm();
    return;
  }
  projects.forEach((project) => {
    const item = document.createElement("a");
    item.href = `/project/${encodeURIComponent(project.id)}`;
    item.className = "list-group-item list-group-item-action";
    if (project.id === state.selectedProjectId) {
      item.classList.add("active");
    }
    item.innerHTML = `
      <div class="d-flex w-100 justify-content-between">
        <strong>${escapeHtml(project.name)}</strong>
        <small>${new Date(project.updated_at).toLocaleDateString()}</small>
      </div>
      <div class="text-muted small">${escapeHtml(project.description || "No description")}</div>
    `;
    // Plain left-click navigates in place; modifier/middle clicks open the real link.
    item.addEventListener("click", (event) => {
      if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) {
        return;
      }
      event.preventDefault();
      selectProject(project.id, { push: true });
    });
    selectors.projectList.appendChild(item);
  });
}

export function selectProject(projectId, { push = false } = {}) {
  const project = getProjectById(projectId);
  if (!project) {
    alert("Project not found.");
    return;
  }
  if (state.selectedProjectId !== projectId) {
    state.selectedProjectId = projectId;
    updateSelectedProjectLabel();
  }
  state.conversationId = null;
  state.conversationProjectId = projectId;
  state.pendingSearchAgentEnabled = state.searchAgentEnabled;
  renderProjectList(state.projects);
  showProjectView(projectId);
  projectSelectionHandler?.(projectId);
  updateUrl({ project: projectId, chat: null, push });
}

export async function loadProjects() {
  try {
    const data = await apiRequest("/projects");
    state.projects = data;
    if (!state.projects.length) {
      state.selectedProjectId = null;
      renderProjectList([]);
      updateSelectedProjectLabel();
      clearProjectForm();
      return;
    }
    if (!state.selectedProjectId || !getProjectById(state.selectedProjectId)) {
      const fallback = state.projects.find((proj) => proj.is_default) || state.projects[0];
      state.selectedProjectId = fallback?.id || null;
    }
    if (state.activeProjectId && !getProjectById(state.activeProjectId)) {
      state.activeProjectId = null;
    }
    renderProjectList(state.projects);
    updateSelectedProjectLabel();
    if (state.activeProjectId) {
      showProjectView(state.activeProjectId);
    } else {
      updateConversationProjectLabel();
      updateProjectDeleteButton(null);
    }
  } catch (error) {
    console.error(error);
    logError("Failed to load projects", error);
  }
}

export async function handleProjectFormSubmit(event) {
  event.preventDefault();
  if (!state.activeProjectId) {
    alert("Select a project to update.");
    return;
  }
  const name = selectors.projectNameInput.value.trim();
  if (!name) {
    alert("Project name is required.");
    return;
  }
  const payload = {
    name,
    description: selectors.projectDescriptionInput.value.trim(),
    notes: selectors.projectNotesInput.value.trim(),
    system_prompt: selectors.projectPromptInput.value.trim(),
  };
  try {
    const updated = await apiRequest(`/projects/${state.activeProjectId}`, {
      method: "PUT",
      body: JSON.stringify(payload),
    });
    const index = state.projects.findIndex((proj) => proj.id === updated.id);
    if (index >= 0) {
      state.projects[index] = updated;
    } else {
      state.projects.push(updated);
    }
    renderProjectList(state.projects);
    updateSelectedProjectLabel();
    updateConversationProjectLabel();
    showProjectView(updated.id);
  } catch (error) {
    alertAndLogError(error, "Failed to update project");
  }
}

export async function createProject() {
  const desired = prompt("New project name", "New Project");
  if (desired === null) {
    return;
  }
  const name = desired.trim();
  if (!name) {
    alert("Project name cannot be empty.");
    return;
  }
  try {
    const created = await apiRequest("/projects", {
      method: "POST",
      body: JSON.stringify({ name, description: "", notes: "", system_prompt: "" }),
    });
    await loadProjects();
    selectProject(created.id);
  } catch (error) {
    alertAndLogError(error, "Failed to create project");
  }
}

export async function deleteActiveProject() {
  if (!state.activeProjectId) {
    alert("Select a project first.");
    return;
  }
  const project = getProjectById(state.activeProjectId);
  if (!project) {
    alert("Project not found.");
    return;
  }
  if (project.is_default) {
    alert("The default project cannot be deleted.");
    return;
  }
  const confirmed = confirm(`Delete project \"${project.name}\"? This will remove its conversations and documents.`);
  if (!confirmed) {
    return;
  }
  try {
    await apiRequest(`/projects/${encodeURIComponent(project.id)}`, { method: "DELETE" });
    state.documentsByProject.delete(project.id);
    if (state.selectedProjectId === project.id) {
      state.selectedProjectId = null;
    }
    if (state.conversationProjectId === project.id) {
      state.conversationId = null;
      state.conversationProjectId = null;
      conversationClearedHandler?.();
    }
    state.activeProjectId = null;
    await workspaceRefreshHandler?.();
    showConversationView();
  } catch (error) {
    alertAndLogError(error, "Failed to delete project");
  }
}

export function registerProjectEvents() {
  selectors.newProjectBtn?.addEventListener("click", createProject);
  selectors.projectForm?.addEventListener("submit", handleProjectFormSubmit);
  selectors.uploadDocumentBtn?.addEventListener("click", handleDocumentUpload);
  selectors.renameProjectBtn?.addEventListener("click", renameProject);
  selectors.projectHeaderTitle?.addEventListener("click", startInlineProjectRename);
  selectors.projectHeaderTitle?.addEventListener("keydown", (event) => {
    if (event.key === "Enter") startInlineProjectRename();
  });
  selectors.deleteProjectBtn?.addEventListener("click", deleteActiveProject);
  selectors.copyProjectIdBtn?.addEventListener("click", copyProjectId);
  selectors.closeProjectViewBtn?.addEventListener("click", () => {
    state.activeProjectId = null;
    showConversationView();
  });
  setupPromptRenderedView();
  setupMaximizeEditor(selectors.maximizeProjectPromptBtn, selectors.projectPromptInput, {
    title: "Project system prompt",
    viewMode: () => !selectors.projectPromptView.hidden,
    renderView: markdownToSafeHtml,
    onClose: renderProjectPromptView,
  });
}

// System prompt shows as rendered markdown when it has content; double-click switches to the textarea,
// blur switches back. An empty prompt always shows the textarea (its placeholder is the affordance).
function renderProjectPromptView() {
  const input = selectors.projectPromptInput;
  const view = selectors.projectPromptView;
  if (!input || !view) return;
  const text = input.value;
  if (!text.trim()) {
    view.hidden = true;
    view.innerHTML = "";
    input.hidden = false;
    return;
  }
  view.innerHTML = markdownToSafeHtml(text);
  view.hidden = false;
  input.hidden = true;
}

function setupPromptRenderedView() {
  const view = selectors.projectPromptView;
  const input = selectors.projectPromptInput;
  if (!view || !input || view.dataset.wired) return;
  view.dataset.wired = "1";
  view.addEventListener("dblclick", () => {
    // keep the user's chosen size when switching
    if (view.offsetHeight) input.style.height = `${view.offsetHeight}px`;
    view.hidden = true;
    input.hidden = false;
    input.focus();
  });
  input.addEventListener("blur", () => {
    if (input.offsetHeight) view.style.height = `${input.offsetHeight}px`;
    renderProjectPromptView();
  });
}
