const state = {
  token: localStorage.getItem("minichatgpt_token") || "",
  conversationId: null,
  conversationProjectId: null,
  projects: [],
  selectedProjectId: null,
  activeProjectId: null,
  documentsByProject: new Map(),
  documentUploadInFlight: false,
  documentChunksByDocument: new Map(),
  loading: false,
  recording: false,
  mediaRecorder: null,
  audioChunks: [],
  ttsEnabled: localStorage.getItem("minichatgpt_tts_enabled") === "true",
  ttsAudio: null,
  ttsAudioUrl: null,
  ttsSessionId: null,
  ttsSpeaking: false,
  ttsSpokenPrefix: "",
  searchAgentEnabled: false,
  pendingSearchAgentEnabled: null,
  captureConfig: null,
  overlayVisible: false,
  talkModeEnabled: false,
  speakerModeEnabled: localStorage.getItem("minichatgpt_speaker_mode") !== "false",
  talkRecognition: null,
  talkStream: null,
  talkRecorder: null,
  talkAudioChunks: [],
  talkSpeechStartAt: null,
  talkSpeechTimer: null,
  talkForceStopTimer: null,
  talkGraceTimer: null,
  talkUserSpeaking: false,
  talkSpeechFinishedLogged: false,
  talkInterruptionSent: false,
  talkPausedForTts: false,
  activityLogEntries: [],
  editingContext: null,
  currentMessages: [],
};

function escapeHtml(value) {
  return value
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#039;");
}

const selectors = {
  conversationList: document.getElementById("conversationList"),
  newConversationBtn: document.getElementById("newConversationBtn"),
  newProjectBtn: document.getElementById("newProjectBtn"),
  messageForm: document.getElementById("messageForm"),
  messageInput: document.getElementById("messageInput"),
  editNotice: document.getElementById("editNotice"),
  editNoticeText: document.getElementById("editNoticeText"),
  cancelEditBtn: document.getElementById("cancelEditBtn"),
  messageList: document.getElementById("messageList"),
  title: document.getElementById("currentConversationTitle"),
  lastUpdated: document.getElementById("lastUpdated"),
  conversationHeader: document.getElementById("conversationHeader"),
  projectHeader: document.getElementById("projectHeader"),
  conversationFooter: document.getElementById("conversationFooter"),
  renameBtn: document.getElementById("renameBtn"),
  changeTokenBtn: document.getElementById("changeTokenBtn"),
  deleteBtn: document.getElementById("deleteBtn"),
  speechBtn: document.getElementById("speechBtn"),
  compactBtn: document.getElementById("compactBtn"),
  moveConversationBtn: document.getElementById("moveConversationBtn"),
  talkModeBtn: document.getElementById("talkModeBtn"),
  ttsToggle: document.getElementById("ttsToggle"),
  searchToolToggle: document.getElementById("searchToolToggle"),
  pushToTalkBtn: document.getElementById("pushToTalkBtn"),
  voiceModeBtn: document.getElementById("voiceModeBtn"),
  voiceOverlay: document.getElementById("voiceOverlay"),
  voiceTalkBtn: document.getElementById("voiceTalkBtn"),
  voiceExitBtn: document.getElementById("voiceExitBtn"),
  talkOverlay: document.getElementById("talkOverlay"),
  talkCloseBtn: document.getElementById("talkCloseBtn"),
  talkStatus: document.getElementById("talkStatus"),
  talkUserIndicator: document.getElementById("talkUserIndicator"),
  talkSpeakerToggle: document.getElementById("talkSpeakerToggle"),
  talkAssistantIndicator: document.getElementById("talkAssistantIndicator"),
  projectList: document.getElementById("projectList"),
  selectedProjectLabel: document.getElementById("selectedProjectLabel"),
  conversationProjectLabel: document.getElementById("conversationProjectLabel"),
  projectView: document.getElementById("projectView"),
  conversationView: document.getElementById("conversationView"),
  projectForm: document.getElementById("projectForm"),
  projectNameInput: document.getElementById("projectNameInput"),
  projectDescriptionInput: document.getElementById("projectDescriptionInput"),
  projectPromptInput: document.getElementById("projectPromptInput"),
  projectViewHint: document.getElementById("projectViewHint"),
  projectHeaderTitle: document.getElementById("projectHeaderTitle"),
  projectHeaderMeta: document.getElementById("projectHeaderMeta"),
  closeProjectViewBtn: document.getElementById("closeProjectViewBtn"),
  documentList: document.getElementById("documentList"),
  documentFileInput: document.getElementById("documentFileInput"),
  uploadDocumentBtn: document.getElementById("uploadDocumentBtn"),
  documentStoreHint: document.getElementById("documentStoreHint"),
  deleteProjectBtn: document.getElementById("deleteProjectBtn"),
  copyProjectIdBtn: document.getElementById("copyProjectIdBtn"),
  chatSpinner: document.getElementById("chatSpinner"),
  documentPreviewModal: document.getElementById("documentPreviewModal"),
  documentPreviewTitle: document.getElementById("documentPreviewTitle"),
  documentPreviewContent: document.getElementById("documentPreviewContent"),
  documentChunksModal: document.getElementById("documentChunksModal"),
  documentChunksTitle: document.getElementById("documentChunksTitle"),
  documentChunksBody: document.getElementById("documentChunksBody"),
  searchAgentModal: document.getElementById("searchAgentModal"),
  searchAgentQuestion: document.getElementById("searchAgentQuestion"),
  searchAgentAnswer: document.getElementById("searchAgentAnswer"),
  activityLog: document.getElementById("activityLog"),
  activityLogCount: document.getElementById("activityLogCount"),
  clearActivityLogBtn: document.getElementById("clearActivityLogBtn"),
  copyActivityLogBtn: document.getElementById("copyActivityLogBtn"),
  activityLogPanel: document.getElementById("activityLogPanel"),
};

const modalRefs = {
  documentPreview: null,
  documentChunks: null,
  searchAgent: null,
};

const LOG_LIMIT = 250;

function formatLogEntry(entry) {
  const timestamp = entry.timestamp.toLocaleTimeString();
  return `[${timestamp}] [${entry.level}] ${entry.message}`;
}

function updateActivityLogUi() {
  if (selectors.activityLog) {
    selectors.activityLog.value = state.activityLogEntries.map(formatLogEntry).join("\n");
    selectors.activityLog.scrollTop = selectors.activityLog.scrollHeight;
  }
  if (selectors.activityLogCount) {
    selectors.activityLogCount.textContent = state.activityLogEntries.length.toString();
  }
}

function describeError(error) {
  if (!error) {
    return "";
  }
  if (typeof error === "string") {
    return error;
  }
  if (error?.message) {
    return error.message;
  }
  if (error?.statusText) {
    return error.statusText;
  }
  try {
    return JSON.stringify(error);
  } catch (_) {
    return String(error);
  }
}

function logEvent(message, level = "info") {
  const entry = {
    message,
    level: level.toUpperCase(),
    timestamp: new Date(),
  };
  state.activityLogEntries.push(entry);
  if (state.activityLogEntries.length > LOG_LIMIT) {
    state.activityLogEntries.shift();
  }
  updateActivityLogUi();
  if (entry.level === "ERROR" && selectors.activityLogPanel && !selectors.activityLogPanel.open) {
    selectors.activityLogPanel.open = true;
  }
}

function logError(message, error) {
  const detail = describeError(error);
  logEvent(detail ? `${message}: ${detail}` : message, "error");
}

function alertAndLogError(error, context = "Unexpected error") {
  logError(context, error);
  alert(error?.message || context);
}

function clearActivityLog() {
  state.activityLogEntries = [];
  updateActivityLogUi();
}

async function copyActivityLog() {
  const content = selectors.activityLog?.value || state.activityLogEntries.map(formatLogEntry).join("\n");
  if (!content) {
    logEvent("Activity log is empty; nothing to copy", "warn");
    return;
  }
  try {
    await navigator.clipboard.writeText(content);
    logEvent("Activity log copied to clipboard", "success");
  } catch (error) {
    logError("Failed to copy activity log", error);
  }
}

function bindGlobalErrorLogging() {
  if (typeof window === "undefined") {
    return;
  }
  window.addEventListener("error", (event) => {
    logError("Runtime error", event.error || event.message || event);
  });
  window.addEventListener("unhandledrejection", (event) => {
    logError("Unhandled promise rejection", event.reason || event);
  });
}

function getLogSnippet(text, limit = 80) {
  if (!text) {
    return "";
  }
  const condensed = text.replace(/\s+/g, " ").trim();
  if (!condensed) {
    return "";
  }
  if (condensed.length <= limit) {
    return condensed;
  }
  return `${condensed.slice(0, limit - 1)}…`;
}

function formatBytes(bytes) {
  if (!Number.isFinite(bytes) || bytes <= 0) {
    return "0 B";
  }
  const units = ["B", "KB", "MB", "GB"];
  let index = 0;
  let value = bytes;
  while (value >= 1024 && index < units.length - 1) {
    value /= 1024;
    index += 1;
  }
  return `${value.toFixed(value < 10 && index > 0 ? 1 : 0)} ${units[index]}`;
}

function describeCaptureConfig(config) {
  if (!config) {
    return "speech";
  }
  const mode = (config.mode || "speech").replace(/-/g, " ");
  if (config.context && config.context !== config.mode) {
    return `${mode} (${config.context})`;
  }
  return mode;
}

function setToken(value) {
  state.token = value;
  if (value) {
    localStorage.setItem("minichatgpt_token", value);
  } else {
    localStorage.removeItem("minichatgpt_token");
  }
}

function promptForToken(force = false) {
  if (!force && state.token) {
    return;
  }
  while (true) {
    const provided = window.prompt("Enter access token", "");
    if (provided === null) {
      if (state.token) {
        return;
      }
      alert("Access token is required to use MiniChatGPT.");
      continue;
    }
    const trimmed = provided.trim();
    if (!trimmed) {
      alert("Token cannot be empty.");
      continue;
    }
    setToken(trimmed);
    refreshWorkspace();
    break;
  }
}

async function apiRequest(path, options = {}, responseType = "json") {
  if (!state.token) {
    promptForToken(true);
  }
  if (!state.token) {
    throw new Error("Set the access token first.");
  }

  const headers = new Headers(options.headers || {});
  headers.set("X-APP-TOKEN", state.token);
  const body = options.body;
  const isFormData = typeof FormData !== "undefined" && body instanceof FormData;
  if (!headers.has("Content-Type") && body && !isFormData) {
    headers.set("Content-Type", "application/json");
  }

  const response = await fetch(`/api${path}`, {
    ...options,
    headers,
  });

  if (response.status === 401) {
    setToken("");
    alert("Access token rejected. Please enter it again.");
    promptForToken(true);
    throw new Error("Unauthorized");
  }

  if (!response.ok) {
    let detail = "Request failed";
    try {
      const payload = await response.json();
      detail = payload.detail || detail;
    } catch (_) {
      // ignore json errors
    }
    throw new Error(detail);
  }

  if (response.status === 204) {
    return null;
  }

  if (responseType === "binary") {
    const buffer = await response.arrayBuffer();
    return {
      buffer,
      contentType: response.headers.get("Content-Type") || "application/octet-stream",
    };
  }

  return response.json();
}

function getProjectById(projectId) {
  if (!projectId) return null;
  return state.projects.find((proj) => proj.id === projectId) || null;
}

function updateSelectedProjectLabel() {
  const label = selectors.selectedProjectLabel;
  if (!label) return;
  const project = getProjectById(state.selectedProjectId);
  if (project) {
    label.textContent = `Project: ${project.name}`;
  } else {
    label.textContent = "Select a project";
  }
}

function updateConversationProjectLabel() {
  const label = selectors.conversationProjectLabel;
  if (!label) return;
  const project =
    getProjectById(state.conversationProjectId) ||
    getProjectById(state.selectedProjectId);
  if (project) {
    label.textContent = `Project: ${project.name}`;
  } else {
    label.textContent = "No project";
  }
}

function showConversationView() {
  selectors.projectHeader?.classList.add("d-none");
  selectors.conversationHeader?.classList.remove("d-none");
  selectors.projectView?.classList.add("d-none");
  selectors.conversationView?.classList.remove("d-none");
  selectors.conversationFooter?.classList.remove("d-none");
  state.activeProjectId = null;
  updateProjectDeleteButton(null);
  updateConversationProjectLabel();
}

function showProjectView(projectId) {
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
  renderDocumentList(projectId);
  loadDocumentsForProject(projectId);
}

function populateProjectForm(project) {
  selectors.projectNameInput.value = project?.name || "";
  selectors.projectDescriptionInput.value = project?.description || "";
  selectors.projectPromptInput.value = project?.system_prompt || "";
  if (!project) {
    if (selectors.projectViewHint) {
      selectors.projectViewHint.textContent = "Select a project to edit its details.";
    }
  }
}

function clearProjectForm() {
  selectors.projectNameInput.value = "";
  selectors.projectDescriptionInput.value = "";
  selectors.projectPromptInput.value = "";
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

function getSearchAgentModal() {
  if (!selectors.searchAgentModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.searchAgent) {
    modalRefs.searchAgent = new window.bootstrap.Modal(selectors.searchAgentModal);
  }
  return modalRefs.searchAgent;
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

async function copyProjectId() {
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

function truncateContent(value, limit = 400) {
  if (!value) return "";
  if (value.length <= limit) {
    return value;
  }
  return `${value.slice(0, limit)}…`;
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

async function loadDocumentsForProject(projectId) {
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

async function handleDocumentUpload() {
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
    const detail = await apiRequest(
      `/projects/${encodeURIComponent(projectId)}/documents/${encodeURIComponent(documentId)}`
    );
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

function showSearchAgentResult(question, answer) {
  const normalizedQuestion = (question || "").trim() || "[No question provided]";
  const normalizedAnswer = (answer || "").trim() || "[No answer returned]";
  if (selectors.searchAgentQuestion) {
    selectors.searchAgentQuestion.textContent = normalizedQuestion;
  }
  if (selectors.searchAgentAnswer) {
    selectors.searchAgentAnswer.textContent = normalizedAnswer;
  }
  const modal = getSearchAgentModal();
  if (modal) {
    modal.show();
    return;
  }
  alert(`Question:\n${normalizedQuestion}\n\nAnswer:\n${normalizedAnswer}`);
}

function updateTtsToggleUi() {
  if (selectors.ttsToggle) {
    selectors.ttsToggle.checked = !!state.ttsEnabled;
  }
}

function updateSearchAgentToggleUi() {
  if (!selectors.searchToolToggle) return;
  let displayValue = state.searchAgentEnabled;
  if (!state.conversationId && state.pendingSearchAgentEnabled !== null) {
    displayValue = state.pendingSearchAgentEnabled;
  }
  selectors.searchToolToggle.checked = !!displayValue;
  selectors.searchToolToggle.disabled = false;
  selectors.searchToolToggle.title = state.conversationId
    ? ""
    : "Applies when the next reply is sent.";
}

async function setSearchAgentEnabled(enabled) {
  if (!selectors.searchToolToggle) return;
  const desired = !!enabled;
  const previous = state.searchAgentEnabled;
  state.searchAgentEnabled = desired;
  updateSearchAgentToggleUi();
  if (!state.conversationId) {
    state.pendingSearchAgentEnabled = desired;
    logEvent(
      `Search agent ${desired ? "will be enabled" : "will be disabled"} once the next reply is sent.`
    );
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

function stopTtsPlayback(preserveSpokenPrefix = false) {
  if (state.ttsAudio) {
    try {
      state.ttsAudio.pause();
    } catch (error) {
      console.warn("Unable to pause TTS audio", error);
    }
  }
  if (state.ttsAudioUrl) {
    URL.revokeObjectURL(state.ttsAudioUrl);
  }
  state.ttsAudio = null;
  state.ttsAudioUrl = null;
  state.ttsSessionId = null;
  state.ttsSpeaking = false;
  if (!preserveSpokenPrefix) {
    state.ttsSpokenPrefix = "";
  }
  resumeTalkModeAfterTts();
}

function setTtsEnabled(enabled) {
  state.ttsEnabled = !!enabled;
  if (state.ttsEnabled) {
    localStorage.setItem("minichatgpt_tts_enabled", "true");
  } else {
    localStorage.removeItem("minichatgpt_tts_enabled");
    stopTtsPlayback();
  }
  updateTtsToggleUi();
}

function splitTextIntoSentences(text) {
  const normalized = (text || "").replace(/\s+/g, " ").trim();
  if (!normalized) return [];
  const parts = normalized.match(/[^.!?]+[.!?]?/g);
  const sentences = (parts || [normalized]).map((part) => part.trim()).filter(Boolean);
  return sentences;
}

async function createTtsAudioForText(text) {
  const audio = await apiRequest(
    "/tts",
    {
      method: "POST",
      body: JSON.stringify({ text }),
    },
    "binary"
  );
  const blob = new Blob([audio.buffer], { type: audio.contentType });
  const url = URL.createObjectURL(blob);
  const playback = new Audio();
  playback.src = url;
  return { playback, url };
}

async function playTtsSentences(sentences) {
  if (!sentences.length) {
    return;
  }
  const sessionId =
    typeof crypto !== "undefined" && crypto.randomUUID ? crypto.randomUUID() : String(Date.now());
  state.ttsSessionId = sessionId;
  state.ttsSpokenPrefix = "";
  state.ttsSpeaking = false;

  const playSentence = async (index) => {
    if (state.ttsSessionId !== sessionId) {
      return;
    }
    if (index >= sentences.length) {
      stopTtsPlayback();
      return;
    }
    let segment;
    try {
      segment = await createTtsAudioForText(sentences[index]);
    } catch (error) {
      console.error("Text-to-speech failed", error);
      logError("Text-to-speech failed", error);
      stopTtsPlayback();
      return;
    }
    if (!segment || state.ttsSessionId !== sessionId) {
      if (segment?.url) {
        URL.revokeObjectURL(segment.url);
      }
      return;
    }
    const { playback, url } = segment;

    const cleanupUrl = () => {
      if (state.ttsAudioUrl === url) {
        state.ttsAudioUrl = null;
      }
      URL.revokeObjectURL(url);
    };

    const handleEnded = () => {
      const currentSentence = (sentences[index] || "").trim();
      if (currentSentence) {
        state.ttsSpokenPrefix = state.ttsSpokenPrefix
          ? `${state.ttsSpokenPrefix} ${currentSentence}`
          : currentSentence;
      }
      cleanupUrl();
      if (state.ttsSessionId === sessionId) {
        playSentence(index + 1);
      }
    };

    const handleError = (error) => {
      cleanupUrl();
      if (state.ttsSessionId === sessionId) {
        console.error("TTS playback failed", error);
        logError("TTS playback failed", error);
        stopTtsPlayback();
      }
    };

    playback.addEventListener("ended", handleEnded, { once: true });
    playback.addEventListener("error", handleError, { once: true });
    state.ttsAudio = playback;
    state.ttsAudioUrl = url;
    state.ttsSpeaking = true;
    maybePauseTalkModeForTts();
    try {
      await playback.play();
    } catch (error) {
      handleError(error);
    }
  };

  playSentence(0);
}

function isTalkOverlayActive() {
  return !!(selectors.talkOverlay && !selectors.talkOverlay.hidden);
}

async function maybeSpeakAssistantReply(text, force = false) {
  const talkOverlayActive = isTalkOverlayActive();
  if (!force && !state.ttsEnabled && !talkOverlayActive) return;
  const trimmed = (text || "").trim();
  if (!trimmed) return;
  stopTtsPlayback();
  const sentences = splitTextIntoSentences(trimmed);
  playTtsSentences(sentences);
}

function appendLocalMessage(role, content) {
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
function appendMessageToLog(message) {
  if (!message) return;
  appendLocalMessage(message.role || "user", message.content || "");
}

async function sendChatMessage(message) {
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
  logEvent(`Submitting message${preview ? `: "${preview}"` : ""}`);
  state.loading = true;
  setChatThinking(true);
  try {
    const body = {
      conversation_id: state.conversationId,
      message: trimmed,
      search_agent_enabled: state.searchAgentEnabled,
    };
    if (
      state.editingContext &&
      state.editingContext.conversationId === state.conversationId
    ) {
      body.edit_from_index = state.editingContext.messageIndex;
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
    state.searchAgentEnabled = !!payload.search_agent_enabled;
    state.pendingSearchAgentEnabled = null;
    updateSearchAgentToggleUi();
    clearEditingContext();
    if (state.selectedProjectId !== payload.project_id) {
      state.selectedProjectId = payload.project_id;
      updateSelectedProjectLabel();
    }
    renderMessages(payload.messages);
    selectors.title.textContent = payload.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(payload.updated_at).toLocaleString()}`;
    updateConversationProjectLabel();
    maybeSpeakAssistantReply(payload.reply, state.overlayVisible);
    await loadConversations();
    logEvent(`Assistant response received${payload.title ? ` for "${payload.title}"` : ""}`, "success");
    return true;
  } catch (error) {
    alertAndLogError(error, "Chat request failed");
    return false;
  } finally {
    state.loading = false;
    setChatThinking(false);
  }
}

function setInlinePushState(stateName) {
  const button = selectors.pushToTalkBtn;
  if (!button) return;
  switch (stateName) {
    case "recording":
      button.textContent = "Release to Send";
      button.disabled = false;
      button.classList.remove("btn-outline-info", "btn-secondary");
      button.classList.add("btn-danger");
      break;
    case "processing":
      button.textContent = "Processing...";
      button.disabled = true;
      button.classList.remove("btn-outline-info", "btn-danger");
      button.classList.add("btn-secondary");
      break;
    case "transcribing":
      button.textContent = "Transcribing...";
      button.disabled = true;
      button.classList.remove("btn-outline-info", "btn-danger");
      button.classList.add("btn-secondary");
      break;
    default:
      button.textContent = "Push To Talk";
      button.disabled = false;
      button.classList.remove("btn-danger", "btn-secondary");
      button.classList.add("btn-outline-info");
      break;
  }
}

function setOverlayTalkState(stateName) {
  const talkButton = selectors.voiceTalkBtn;
  if (!talkButton) return;
  switch (stateName) {
    case "recording":
      talkButton.textContent = "Release to Send";
      talkButton.classList.add("recording");
      talkButton.classList.remove("processing");
      talkButton.disabled = false;
      break;
    case "processing":
      talkButton.textContent = "Processing...";
      talkButton.classList.remove("recording");
      talkButton.classList.add("processing");
      talkButton.disabled = true;
      break;
    case "transcribing":
      talkButton.textContent = "Transcribing...";
      talkButton.classList.remove("recording");
      talkButton.classList.add("processing");
      talkButton.disabled = true;
      break;
    default:
      talkButton.textContent = "Hold to Talk";
      talkButton.classList.remove("recording", "processing");
      talkButton.disabled = false;
      break;
  }
}

function showVoiceOverlay() {
  if (!selectors.voiceOverlay) return;
  selectors.voiceOverlay.hidden = false;
  state.overlayVisible = true;
  setOverlayTalkState("idle");
}

function hideVoiceOverlay() {
  if (!selectors.voiceOverlay) return;
  selectors.voiceOverlay.hidden = true;
  state.overlayVisible = false;
  setOverlayTalkState("idle");
  stopTtsPlayback();
  if (state.recording && state.captureConfig?.context === "overlay") {
    stopRecordingSession();
  }
}

function supportsTalkRecognition() {
  return typeof window !== "undefined" && (window.SpeechRecognition || window.webkitSpeechRecognition);
}

function getSpeechRecognitionCtor() {
  return window.SpeechRecognition || window.webkitSpeechRecognition;
}

function setSpeakerModeEnabled(enabled) {
  state.speakerModeEnabled = !!enabled;
  if (selectors.talkSpeakerToggle) {
    selectors.talkSpeakerToggle.checked = state.speakerModeEnabled;
  }
  if (state.speakerModeEnabled) {
    localStorage.removeItem("minichatgpt_speaker_mode");
  } else {
    localStorage.setItem("minichatgpt_speaker_mode", "false");
  }
  maybePauseTalkModeForTts();
  updateTalkStatusUi();
}

function setTalkModeEnabled(enabled) {
  const desired = !!enabled;
  if (
    desired &&
    (!supportsTalkRecognition() || typeof MediaRecorder === "undefined" || !navigator.mediaDevices)
  ) {
    alert("Talk mode is not supported in this browser.");
    state.talkModeEnabled = false;
    updateTalkStatusUi();
    return;
  }
  state.talkModeEnabled = desired;
  logEvent(state.talkModeEnabled ? "Talk mode enabled" : "Talk mode disabled");
  if (!state.talkModeEnabled) {
    stopTalkRecognition();
    stopTalkRecorder();
    stopTalkStream();
  } else {
    startTalkRecognition();
  }
  maybePauseTalkModeForTts();
  updateTalkStatusUi();
}

function updateTalkIndicators({ listening, userSpeaking, assistantSpeaking, pausedForTts }) {
  if (selectors.talkStatus) {
    let status = "Idle";
    if (!state.talkModeEnabled) {
      status = "Talk mode off";
    } else if (userSpeaking) {
      status = "User speaking…";
    } else if (pausedForTts) {
      status = "Paused (speaker mode during TTS)";
    } else if (listening) {
      status = "Listening";
    } else {
      status = "Restarting listener…";
    }
    selectors.talkStatus.textContent = status;
  }
  if (selectors.talkUserIndicator) {
    selectors.talkUserIndicator.classList.toggle("bg-warning", !!userSpeaking);
    selectors.talkUserIndicator.classList.toggle("text-dark", !!userSpeaking);
    selectors.talkUserIndicator.classList.toggle("bg-secondary", !userSpeaking);
  }
  if (selectors.talkAssistantIndicator) {
    selectors.talkAssistantIndicator.classList.toggle("bg-info", !!assistantSpeaking);
    selectors.talkAssistantIndicator.classList.toggle("bg-secondary", !assistantSpeaking);
    selectors.talkAssistantIndicator.classList.toggle("text-dark", !!assistantSpeaking);
  }
}

function updateTalkStatusUi() {
  const listening = !!state.talkRecognition && state.talkModeEnabled && !state.talkPausedForTts;
  const userSpeaking = !!state.talkUserSpeaking;
  const assistantSpeaking = isAssistantSpeaking();
  updateTalkIndicators({
    listening,
    userSpeaking,
    assistantSpeaking,
    pausedForTts: !!state.talkPausedForTts,
  });
}

function openTalkOverlay() {
  if (!selectors.talkOverlay) return;
  selectors.talkOverlay.hidden = false;
  if (selectors.talkSpeakerToggle) {
    selectors.talkSpeakerToggle.checked = state.speakerModeEnabled;
  }
  setTalkModeEnabled(true);
  updateTalkStatusUi();
}

function hideTalkOverlay() {
  if (!selectors.talkOverlay) return;
  selectors.talkOverlay.hidden = true;
  setTalkModeEnabled(false);
}

async function ensureTalkStream() {
  if (state.talkStream) {
    return state.talkStream;
  }
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    state.talkStream = stream;
    return stream;
  } catch (error) {
    alert("Unable to access microphone for Talk mode.");
    logError("Talk mode microphone access failed", error);
    throw error;
  }
}

function stopTalkStream() {
  if (state.talkStream) {
    state.talkStream.getTracks().forEach((track) => track.stop());
    state.talkStream = null;
  }
}

function stopTalkRecorder() {
  const recorder = state.talkRecorder;
  if (recorder) {
    try {
      recorder.stop();
    } catch (error) {
      console.warn("Talk recorder stop failed", error);
    }
  }
  state.talkRecorder = null;
  state.talkAudioChunks = [];
  state.talkSpeechStartAt = null;
  if (state.talkForceStopTimer) {
    clearTimeout(state.talkForceStopTimer);
    state.talkForceStopTimer = null;
  }
  state.talkUserSpeaking = false;
  updateTalkStatusUi();
}

function clearTalkSpeechTimers() {
  if (state.talkSpeechTimer) {
    clearTimeout(state.talkSpeechTimer);
    state.talkSpeechTimer = null;
  }
  if (state.talkForceStopTimer) {
    clearTimeout(state.talkForceStopTimer);
    state.talkForceStopTimer = null;
  }
  if (state.talkGraceTimer) {
    clearTimeout(state.talkGraceTimer);
    state.talkGraceTimer = null;
  }
}

function handleTalkRecordingStop(shouldTranscribe, mimeType) {
  const chunks = state.talkAudioChunks.slice();
  state.talkAudioChunks = [];
  state.talkSpeechStartAt = null;
  clearTalkSpeechTimers();
  state.talkUserSpeaking = false;
  updateTalkStatusUi();
  if (!shouldTranscribe || !chunks.length) {
    return;
  }
  const blob = new Blob(chunks, { type: mimeType || "audio/webm" });
  const input = selectors.messageInput;
  const existingValue = input?.value || "";
  const selectionStart =
    typeof input?.selectionStart === "number" ? input.selectionStart : existingValue.length;
  const selectionEnd =
    typeof input?.selectionEnd === "number" ? input.selectionEnd : selectionStart;
  const beforeCursor = existingValue.slice(0, selectionStart);
  const afterCursor = existingValue.slice(selectionEnd);
  const promptContext = beforeCursor ? beforeCursor.slice(-500) : "";
  uploadTranscript(blob, {
    mode: "talk-mode",
    context: "talk-mode",
    promptContext,
    onUploadStart: () => {
      logEvent("Uploading Talk mode audio");
    },
    onTranscript: async (text) => {
      const transcript = (text || "").trim();
      if (!transcript) {
        logEvent("Talk mode transcript was empty", "warn");
        return;
      }
      let insertion = transcript;
      const needsSpaceBefore = beforeCursor && !/\s$/.test(beforeCursor);
      if (needsSpaceBefore && !/^\s/.test(transcript)) {
        insertion = ` ${transcript}`;
      }
      const updatedValue = `${beforeCursor}${insertion}${afterCursor}`;
      input.value = updatedValue;
      const caret = selectionStart + insertion.length;
      try {
        input.setSelectionRange(caret, caret);
      } catch (_) {
        // ignore
      }
      input.focus();
      const snippet = getLogSnippet(transcript, 120);
      logEvent(snippet ? `Talk mode transcript: "${snippet}"` : "Talk mode transcript received");
      const overlayActive = state.talkModeEnabled && selectors.talkOverlay && !selectors.talkOverlay.hidden;
      if (overlayActive) {
        if (state.loading) {
          logEvent("Talk mode transcript ready but waiting for current reply to finish", "warn");
          return;
        }
        selectors.messageInput.value = "";
        appendLocalMessage("user", transcript);
        await sendChatMessage(transcript);
      }
    },
    onError: () => {},
  });
}

async function startTalkRecognition() {
  if (!state.talkModeEnabled) return;
  if (!supportsTalkRecognition()) {
    alert("Talk mode is not supported in this browser (SpeechRecognition missing).");
    logError("Talk mode unsupported", new Error("SpeechRecognition missing"));
    return;
  }
  if (typeof MediaRecorder === "undefined") {
    alert("Talk mode is not supported in this browser (MediaRecorder missing).");
    logError("Talk mode recorder unsupported", new Error("MediaRecorder missing"));
    return;
  }
  try {
    await ensureTalkStream();
  } catch {
    return;
  }
  if (state.talkRecognition) {
    return;
  }
  const Ctor = getSpeechRecognitionCtor();
  const recognition = new Ctor();
  recognition.continuous = false;
  recognition.interimResults = false;
  if (navigator?.language) {
    recognition.lang = navigator.language;
  }
  recognition.onstart = () => {
    state.talkPausedForTts = false;
    logEvent("Talk mode listener started");
    updateTalkStatusUi();
  };
  recognition.onend = () => {
    state.talkRecognition = null;
    clearTalkSpeechTimers();
    state.talkUserSpeaking = false;
    if (state.talkModeEnabled && !state.talkPausedForTts) {
      setTimeout(startTalkRecognition, 300);
    }
    if (state.talkModeEnabled) {
      logEvent("Talk mode listener restarted");
    }
    updateTalkStatusUi();
  };
  recognition.onerror = (event) => {
    logError("Talk mode listener error", event?.error || event);
    if (state.talkUserSpeaking) {
      clearTalkSpeechTimers();
      state.talkUserSpeaking = false;
    }
    updateTalkStatusUi();
  };
  recognition.onspeechstart = () => {
    state.talkUserSpeaking = true;
    state.talkInterruptionSent = false;
    state.talkSpeechFinishedLogged = false;
    state.talkSpeechStartAt = Date.now();
    state.talkAudioChunks = [];
    logEvent("Talk mode: speech detected");
    clearTalkSpeechTimers();
    state.talkSpeechTimer = setTimeout(() => {
      if (state.talkUserSpeaking) {
        handleTalkInterruptionThreshold();
      }
    }, 2000);
    state.talkForceStopTimer = setTimeout(() => {
      if (state.talkUserSpeaking) {
        if (state.talkRecorder) {
          try {
            state.talkRecorder.stop();
          } catch (error) {
            logError("Talk recorder forced stop failed", error);
          }
        }
        finishTalkSpeech("forced timeout");
      }
    }, 20000);
    try {
      const recorder = new MediaRecorder(state.talkStream);
      state.talkRecorder = recorder;
      recorder.ondataavailable = (event) => {
        if (event.data?.size > 0) {
          state.talkAudioChunks.push(event.data);
        }
      };
      recorder.onstop = () => {
        const duration = state.talkSpeechStartAt ? Date.now() - state.talkSpeechStartAt : 0;
        const shouldTranscribe = (duration || 0) >= 2000;
        state.talkRecorder = null;
        finishTalkSpeech("recorder stop", duration);
        handleTalkRecordingStop(shouldTranscribe, recorder.mimeType);
      };
      recorder.start();
    } catch (error) {
      logError("Talk mode recorder failed", error);
    }
    updateTalkStatusUi();
  };
  const TALK_SPEECH_GRACE_MS = 2000;
  const finishTalkSpeechNow = (reason, durationOverride = null) => {
    if (state.talkSpeechFinishedLogged) {
      return;
    }
    const duration = durationOverride ?? (state.talkSpeechStartAt ? Date.now() - state.talkSpeechStartAt : 0);
    const shouldTranscribe = duration >= 2000;
    logEvent(
      shouldTranscribe
        ? `Talk mode speech ended (${(duration / 1000).toFixed(1)}s)${reason ? ` [${reason}]` : ""}`
        : `Talk mode speech too short; ignored${reason ? ` [${reason}]` : ""}`
    );
    state.talkSpeechFinishedLogged = true;
    clearTalkSpeechTimers();
    state.talkUserSpeaking = false;
    if (state.talkRecorder) {
      try {
        state.talkRecorder.stop();
      } catch (error) {
        logError("Talk recorder stop failed", error);
      }
    }
    if (!shouldTranscribe) {
      state.talkAudioChunks = [];
    }
    updateTalkStatusUi();
  };
  const finishTalkSpeech = (reason, durationOverride = null) => {
    if (state.talkSpeechFinishedLogged) {
      return;
    }
    const useGrace =
      reason === "speechend" || reason === "soundend" || reason === "audioend" || reason === "recorder stop";
    if (useGrace && !state.talkGraceTimer) {
      state.talkGraceTimer = setTimeout(() => {
        state.talkGraceTimer = null;
        finishTalkSpeechNow(reason, durationOverride);
      }, TALK_SPEECH_GRACE_MS);
      return;
    }
    finishTalkSpeechNow(reason, durationOverride);
  };
  recognition.onspeechend = () => finishTalkSpeech("speechend");
  recognition.onsoundend = () => finishTalkSpeech("soundend");
  recognition.onaudioend = () => {
    if (state.talkUserSpeaking) {
      finishTalkSpeech("audioend");
    }
  };
  state.talkRecognition = recognition;
  try {
    recognition.start();
  } catch (error) {
    logError("Talk mode failed to start", error);
  }
  updateTalkStatusUi();
}

function stopTalkRecognition(pausedForTts = false) {
  state.talkPausedForTts = pausedForTts;
  clearTalkSpeechTimers();
  state.talkUserSpeaking = false;
  if (state.talkRecognition) {
    try {
      state.talkRecognition.onend = null;
      state.talkRecognition.stop();
    } catch (_) {
      // ignore
    }
  }
  state.talkRecognition = null;
  stopTalkRecorder();
  updateTalkStatusUi();
}

function handleTalkInterruptionThreshold() {
  if (state.talkInterruptionSent) return;
  if (!isAssistantSpeaking()) return;
  state.talkInterruptionSent = true;
  logEvent("Talk mode: interrupting assistant after 2s of speech");
  stopTtsPlayback(true);
  interruptAssistantPlayback();
}

async function interruptAssistantPlayback() {
  if (!state.conversationId) {
    return;
  }
  const spokenText = (state.ttsSpokenPrefix || "").trim();
  if (!spokenText) {
    stopTtsPlayback();
    return;
  }
  try {
    const detail = await apiRequest(`/conversations/${state.conversationId}/interrupt`, {
      method: "POST",
      body: JSON.stringify({ spoken_text: spokenText }),
    });
    state.conversationId = detail.id;
    selectors.title.textContent = detail.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(detail.updated_at).toLocaleString()}`;
    renderMessages(detail.messages);
    logEvent("Assistant playback interrupted", "info");
  } catch (error) {
    logError("Failed to interrupt assistant playback", error);
  }
}

function isAssistantSpeaking() {
  return !!(state.ttsAudio && state.ttsSpeaking);
}

function maybePauseTalkModeForTts() {
  const shouldPause =
    state.talkModeEnabled && state.speakerModeEnabled && (isAssistantSpeaking() || state.ttsSpeaking);
  if (shouldPause) {
    stopTalkRecognition(true);
  } else if (state.talkModeEnabled && !state.talkRecognition && !state.talkPausedForTts) {
    startTalkRecognition();
  }
  updateTalkStatusUi();
}

function resumeTalkModeAfterTts() {
  if (state.talkModeEnabled && state.talkPausedForTts) {
    state.talkPausedForTts = false;
    startTalkRecognition();
  }
  updateTalkStatusUi();
}
function buildDictationConfig(options = {}) {
  const beforeCursor = options.beforeCursor ?? "";
  const afterCursor = options.afterCursor ?? "";
  const selectionStart =
    typeof options.selectionStart === "number" ? options.selectionStart : beforeCursor.length;
  const promptContext = options.promptContext || "";
  return {
    mode: "dictation",
    context: "dictation",
    promptContext,
    onRecordingStart: () => {
      selectors.speechBtn.textContent = "Stop";
      selectors.speechBtn.classList.add("btn-danger");
    },
    onRecordingStop: () => {
      selectors.speechBtn.textContent = "Processing...";
      selectors.speechBtn.disabled = true;
    },
    onUploadStart: () => {
      selectors.speechBtn.textContent = "Transcribing...";
    },
    onUploadEnd: () => {
      resetSpeechButton();
    },
    onTranscript: async (text) => {
      const transcript = text || "";
      let insertion = transcript;
      const needsSpaceBefore = beforeCursor && !/\s$/.test(beforeCursor);
      if (needsSpaceBefore && !/^\s/.test(transcript)) {
        insertion = ` ${transcript}`;
      }
      const input = selectors.messageInput;
      const updatedValue = `${beforeCursor}${insertion}${afterCursor}`;
      input.value = updatedValue;
      const caret = selectionStart + insertion.length;
      try {
        input.setSelectionRange(caret, caret);
      } catch (_) {
        // ignore selection errors
      }
      input.focus();
    },
    onError: () => {
      resetSpeechButton();
    },
  };
}

function buildPushToTalkConfig(context) {
  const setState = context === "overlay" ? setOverlayTalkState : setInlinePushState;
  return {
    mode: "push-to-talk",
    context,
    onRecordingStart: () => {
      stopTtsPlayback();
      setState("recording");
    },
    onRecordingStop: () => setState("processing"),
    onUploadStart: () => setState("transcribing"),
    onUploadEnd: () => setState("idle"),
    onTranscript: async (text) => {
      const trimmed = (text || "").trim();
      if (!trimmed) {
        alert("Transcript was empty.");
        return;
      }
      if (state.loading) {
        alert("Please wait for the current response before sending another message.");
        return;
      }
      // Echo user transcript immediately before request goes out
      selectors.messageInput.value = "";
      appendLocalMessage("user", trimmed);
      await sendChatMessage(trimmed);
    },
    onError: () => setState("idle"),
  };
}

function supportsSpeechCapture() {
  return typeof MediaRecorder !== "undefined" && navigator.mediaDevices && navigator.mediaDevices.getUserMedia;
}

async function startRecordingSession(config) {
  if (!supportsSpeechCapture()) {
    alert("Speech capture is not supported in this browser.");
    logError("Speech capture not supported", new Error("unsupported"));
    return false;
  }
  if (state.recording || state.mediaRecorder) {
    return false;
  }
  const captureConfig = { ...config, requestedStop: false, stopping: false };
  state.captureConfig = captureConfig;
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    state.audioChunks = [];
    const recorder = new MediaRecorder(stream);
    state.mediaRecorder = recorder;
    recorder.ondataavailable = (event) => {
      if (event.data.size > 0) {
        state.audioChunks.push(event.data);
      }
    };
    recorder.onstop = () => {
      logEvent(`Stopped ${describeCaptureConfig(captureConfig)} recording`);
      stream.getTracks().forEach((track) => track.stop());
      state.recording = false;
      state.mediaRecorder = null;
      const chunks = state.audioChunks.slice();
      state.audioChunks = [];
      state.captureConfig = null;
      const blob = new Blob(chunks, {
        type: recorder.mimeType || "audio/webm",
      });
      uploadTranscript(blob, captureConfig);
    };
    recorder.start();
    state.recording = true;
    captureConfig.onRecordingStart?.();
    logEvent(`Started ${describeCaptureConfig(captureConfig)} recording`);
    if (captureConfig.requestedStop) {
      stopRecordingSession();
    }
    return true;
  } catch (error) {
    console.error(error);
    state.captureConfig = null;
    captureConfig.onError?.(error);
    alert("Unable to access microphone.");
    logError("Unable to access microphone", error);
    return false;
  }
}

function stopRecordingSession() {
  const recorder = state.mediaRecorder;
  if (!recorder) {
    return;
  }
  const config = state.captureConfig;
  if (config && !config.stopping) {
    config.stopping = true;
    config.onRecordingStop?.();
  }
  try {
    recorder.stop();
  } catch (error) {
    console.error(error);
    logError("Failed to stop recording session", error);
  }
}

function requestStopForContext(context) {
  const config = state.captureConfig;
  if (!config || config.context !== context) {
    return;
  }
  if (state.mediaRecorder && state.recording) {
    stopRecordingSession();
  } else {
    config.requestedStop = true;
    if (context === "overlay") {
      setOverlayTalkState("idle");
    } else if (context === "inline") {
      setInlinePushState("idle");
    }
  }
}

async function uploadTranscript(blob, config) {
  if (!blob || !blob.size) {
    alert("Recording was empty.");
    logError("Recording was empty", new Error("empty"));
    config?.onError?.(new Error("empty"));
    config?.onUploadEnd?.();
    return;
  }
  config?.onUploadStart?.();
  const contextLabel = describeCaptureConfig(config);
  logEvent(`Uploading ${contextLabel} audio for transcription`);
  const formData = new FormData();
  formData.append("file", blob, "speech.webm");
  if (state.conversationId) {
    formData.append("conversation_id", state.conversationId);
  }
  if (config?.promptContext) {
    formData.append("prompt_context", config.promptContext);
  }
  try {
    const response = await apiRequest("/transcribe", {
      method: "POST",
      body: formData,
    });
    const transcript = response.transcript || "";
    await config?.onTranscript?.(transcript);
    const snippet = getLogSnippet(transcript);
    logEvent(
      snippet
        ? `Transcript received (${contextLabel}): "${snippet}"`
        : `Transcript received (${contextLabel})`,
      "success"
    );
  } catch (error) {
    alertAndLogError(error, "Transcription failed");
    config?.onError?.(error);
  } finally {
    config?.onUploadEnd?.();
  }
}

function renderProjectList(projects = []) {
  selectors.projectList.innerHTML = "";
  if (!projects.length) {
    selectors.projectList.innerHTML = '<div class="text-muted">No projects yet.</div>';
    clearProjectForm();
    return;
  }
  projects.forEach((project) => {
    const item = document.createElement("button");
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
    item.onclick = () => handleProjectSelection(project.id);
    selectors.projectList.appendChild(item);
  });
}

function renderConversationList(conversations = []) {
  selectors.conversationList.innerHTML = "";
  if (!state.selectedProjectId) {
    selectors.conversationList.innerHTML =
      '<div class="text-muted">Create or select a project to view conversations.</div>';
    return;
  }
  if (!conversations.length) {
    selectors.conversationList.innerHTML = '<div class="text-muted">No conversations yet.</div>';
    return;
  }
  conversations.forEach((convo) => {
    const item = document.createElement("button");
    item.className = "list-group-item list-group-item-action";
    if (convo.id === state.conversationId) {
      item.classList.add("active");
    }
    item.innerHTML = `
      <div class="d-flex w-100 justify-content-between">
        <strong>${escapeHtml(convo.title || "Untitled")}</strong>
        <small>${new Date(convo.updated_at).toLocaleString()}</small>
      </div>
      <div class="text-muted">${convo.id}</div>
    `;
    item.onclick = () => selectConversation(convo.id);
    selectors.conversationList.appendChild(item);
  });
}

function handleProjectSelection(projectId) {
  const project = getProjectById(projectId);
  if (!project) {
    alert("Project not found.");
    return;
  }
  if (state.selectedProjectId !== projectId) {
    state.selectedProjectId = projectId;
    updateSelectedProjectLabel();
    loadConversations();
  }
  state.conversationId = null;
  state.conversationProjectId = projectId;
  state.pendingSearchAgentEnabled = state.searchAgentEnabled;
  updateSearchAgentToggleUi();
  renderProjectList(state.projects);
  showProjectView(projectId);
}

function clearEditingContext() {
  state.editingContext = null;
  if (selectors.editNotice) {
    selectors.editNotice.classList.add("d-none");
  }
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
  const target = state.currentMessages[context.messageIndex];
  if (!target || target.role !== "user") {
    clearEditingContext();
    return;
  }
  const timestamp = target.created_at
    ? new Date(target.created_at).toLocaleString()
    : "previous message";
  selectors.editNoticeText.textContent = `Editing message from ${timestamp}. Submit to replace it.`;
  selectors.editNotice.classList.remove("d-none");
}

function beginEditingMessage(messageIndex) {
  if (!state.conversationId) return;
  const target = state.currentMessages[messageIndex];
  if (!target || target.role !== "user") return;
  state.editingContext = {
    conversationId: state.conversationId,
    messageIndex,
    createdAt: target.created_at,
  };
  selectors.messageInput.value = target.content;
  selectors.messageInput.focus();
  try {
    const end = target.content.length;
    selectors.messageInput.setSelectionRange(end, end);
  } catch (_) {
    // selection can fail on some mobile keyboards; ignore
  }
  updateEditNotice();
}

function renderMessages(messages = []) {
  showConversationView();
  selectors.messageList.innerHTML = "";
  state.currentMessages = Array.isArray(messages) ? messages.slice() : [];
  if (state.editingContext && state.editingContext.conversationId !== state.conversationId) {
    clearEditingContext();
  }
  if (!messages.length) {
    selectors.messageList.innerHTML = '<div class="text-muted">No messages yet.</div>';
    clearEditingContext();
    return;
  }
  messages.forEach((msg, index) => {
    const wrapper = document.createElement("div");
    wrapper.className = `chat-message ${msg.role}`;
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
        searchRuns.forEach((run, index) => {
          const button = document.createElement("button");
          button.type = "button";
          button.className = "btn btn-outline-secondary btn-xs";
          button.textContent = "Search agent result";
          button.addEventListener("click", () => {
            showSearchAgentResult(run.question, run.answer);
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
    body.innerHTML = escapeHtml(msg.content).replace(/\n/g, "<br>");

    wrapper.appendChild(header);
    wrapper.appendChild(body);
    selectors.messageList.appendChild(wrapper);
  });
  updateEditNotice();
  selectors.messageList.scrollTop = selectors.messageList.scrollHeight;
}

async function loadProjects() {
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

async function loadConversations() {
  if (!state.selectedProjectId) {
    renderConversationList([]);
    return;
  }
  try {
    const encodedProject = encodeURIComponent(state.selectedProjectId);
    const data = await apiRequest(`/conversations?project_id=${encodedProject}`);
    renderConversationList(data);
  } catch (error) {
    console.error(error);
    logError("Failed to load conversations", error);
  }
}

async function refreshWorkspace() {
  state.documentsByProject.clear();
  state.documentChunksByDocument.clear();
  await loadProjects();
  if (state.selectedProjectId) {
    await loadDocumentsForProject(state.selectedProjectId);
  }
  await loadConversations();
}

async function selectConversation(conversationId) {
  try {
    const convo = await apiRequest(`/conversations/${conversationId}`);
    if (state.editingContext && state.editingContext.conversationId !== conversationId) {
      clearEditingContext();
    }
    state.conversationId = conversationId;
    state.conversationProjectId = convo.project_id;
    state.searchAgentEnabled = !!convo.search_agent_enabled;
    state.pendingSearchAgentEnabled = null;
    updateSearchAgentToggleUi();
    if (state.selectedProjectId !== convo.project_id) {
      state.selectedProjectId = convo.project_id;
      updateSelectedProjectLabel();
    }
    state.activeProjectId = null;
    selectors.title.textContent = convo.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(convo.updated_at).toLocaleString()}`;
    renderMessages(convo.messages);
    updateConversationProjectLabel();
    await loadConversations();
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
  }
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

async function handleProjectFormSubmit(event) {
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

async function createProject() {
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
      body: JSON.stringify({ name, description: "", system_prompt: "" }),
    });
    await loadProjects();
    handleProjectSelection(created.id);
  } catch (error) {
    alertAndLogError(error, "Failed to create project");
  }
}

async function deleteActiveProject() {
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
  const confirmed = confirm(
    `Delete project "${project.name}"? This will remove its conversations and documents.`
  );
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
      renderMessages([]);
    }
    state.activeProjectId = null;
    await refreshWorkspace();
    showConversationView();
  } catch (error) {
    alertAndLogError(error, "Failed to delete project");
  }
}

function prepareNewConversation() {
  if (!state.selectedProjectId) {
    alert("Create or select a project first.");
    return;
  }
  clearEditingContext();
  state.conversationId = null;
  state.conversationProjectId = state.selectedProjectId;
  state.pendingSearchAgentEnabled = state.searchAgentEnabled;
  updateSearchAgentToggleUi();
  state.activeProjectId = null;
  showConversationView();
  selectors.title.textContent = "Start chatting";
  selectors.lastUpdated.textContent = "New conversation";
  renderMessages([]);
  updateConversationProjectLabel();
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
  const confirmCompact = confirm(
    "This will replace the entire history with a concise summary. Continue?"
  );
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
  const options = state.projects
    .map(
      (project, index) =>
        `${index + 1}. ${project.name}${
          project.id === state.conversationProjectId ? " (current)" : ""
        }`
    )
    .join("\n");
  const answer = prompt(
    `Move conversation to which project?\n${options}\n(Enter number or project name)`
  );
  if (answer === null) {
    return;
  }
  const trimmed = answer.trim();
  let target = null;
  const numeric = parseInt(trimmed, 10);
  if (!Number.isNaN(numeric) && state.projects[numeric - 1]) {
    target = state.projects[numeric - 1];
  }
  if (!target && trimmed) {
    target = state.projects.find(
      (project) => project.name.toLowerCase() === trimmed.toLowerCase()
    );
  }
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
    selectors.title.textContent = detail.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(detail.updated_at).toLocaleString()}`;
    renderMessages(detail.messages);
    updateConversationProjectLabel();
    state.selectedProjectId = detail.project_id;
    updateSelectedProjectLabel();
    await loadConversations();
    renderProjectList(state.projects);
  } catch (error) {
    alertAndLogError(error, "Failed to move conversation");
  }
}

function resetSpeechButton() {
  selectors.speechBtn.disabled = false;
  selectors.speechBtn.textContent = "🎤 Speech";
  selectors.speechBtn.classList.remove("btn-danger");
}
async function handleSpeechButton() {
  if (state.captureConfig?.context === "dictation" && state.recording) {
    selectors.speechBtn.textContent = "Processing...";
    selectors.speechBtn.disabled = true;
    stopRecordingSession();
    return;
  }
  const input = selectors.messageInput;
  const existingValue = input?.value || "";
  const selectionStart =
    typeof input?.selectionStart === "number" ? input.selectionStart : existingValue.length;
  const selectionEnd =
    typeof input?.selectionEnd === "number" ? input.selectionEnd : selectionStart;
  const beforeCursor = existingValue.slice(0, selectionStart);
  const afterCursor = existingValue.slice(selectionEnd);
  const promptContext = beforeCursor ? beforeCursor.slice(-500) : "";
  const started = await startRecordingSession(
    buildDictationConfig({
      beforeCursor,
      afterCursor,
      selectionStart,
      promptContext,
    })
  );
  if (!started) {
    resetSpeechButton();
  }
}

function registerPushToTalkButton(button, context) {
  if (!button) return;
  let activePointerId = null;
  const setState = context === "overlay" ? setOverlayTalkState : setInlinePushState;

  const startHandler = async (event) => {
    event.preventDefault();
    if (state.recording && state.captureConfig?.context !== context) {
      alert("Finish the current recording before starting another one.");
      return;
    }
    if (button.setPointerCapture) {
      activePointerId = event.pointerId;
      try {
        button.setPointerCapture(event.pointerId);
      } catch (_) {
        activePointerId = null;
      }
    }
    setState("recording");
    const started = await startRecordingSession(buildPushToTalkConfig(context));
    if (!started) {
      setState("idle");
      if (activePointerId !== null && button.releasePointerCapture) {
        try {
          button.releasePointerCapture(activePointerId);
        } catch (_) {
          // ignore
        }
      }
      activePointerId = null;
    }
  };

  const endHandler = (event) => {
    event.preventDefault();
    if (activePointerId !== null && button.releasePointerCapture) {
      try {
        button.releasePointerCapture(activePointerId);
      } catch (_) {
        // ignore
      }
      activePointerId = null;
    }
    requestStopForContext(context);
  };

  button.addEventListener("pointerdown", startHandler);
  ["pointerup", "pointercancel", "pointerleave"].forEach((type) => {
    button.addEventListener(type, endHandler);
  });
}

function registerEvents() {
  selectors.newConversationBtn.addEventListener("click", prepareNewConversation);
  selectors.newProjectBtn?.addEventListener("click", createProject);
  selectors.projectForm?.addEventListener("submit", handleProjectFormSubmit);
  selectors.uploadDocumentBtn?.addEventListener("click", handleDocumentUpload);
  selectors.deleteProjectBtn?.addEventListener("click", deleteActiveProject);
  selectors.copyProjectIdBtn?.addEventListener("click", copyProjectId);
  selectors.closeProjectViewBtn?.addEventListener("click", () => {
    state.activeProjectId = null;
    showConversationView();
  });
  selectors.changeTokenBtn.addEventListener("click", () => {
    setToken("");
    promptForToken(true);
  });
  selectors.messageForm.addEventListener("submit", (event) => {
    event.preventDefault();
    submitMessage();
  });
  selectors.messageInput.addEventListener("keydown", (event) => {
    if (event.key === "Enter" && !event.shiftKey) {
      event.preventDefault();
      submitMessage();
    }
  });
  selectors.cancelEditBtn?.addEventListener("click", () => {
    clearEditingContext();
    selectors.messageInput.value = "";
  });
  selectors.renameBtn.addEventListener("click", renameConversation);
  selectors.deleteBtn.addEventListener("click", deleteConversation);
  selectors.speechBtn.addEventListener("click", handleSpeechButton);
  selectors.compactBtn.addEventListener("click", compactConversation);
  selectors.moveConversationBtn?.addEventListener("click", moveConversationToProject);
  selectors.searchToolToggle?.addEventListener("change", (event) => {
    setSearchAgentEnabled(event.target.checked);
  });
  if (selectors.ttsToggle) {
    selectors.ttsToggle.addEventListener("change", (event) => {
      setTtsEnabled(event.target.checked);
    });
  }
  registerPushToTalkButton(selectors.pushToTalkBtn, "inline");
  registerPushToTalkButton(selectors.voiceTalkBtn, "overlay");
  selectors.voiceModeBtn?.addEventListener("click", showVoiceOverlay);
  selectors.voiceExitBtn?.addEventListener("click", hideVoiceOverlay);
  selectors.talkModeBtn?.addEventListener("click", openTalkOverlay);
  selectors.talkCloseBtn?.addEventListener("click", hideTalkOverlay);
  selectors.talkSpeakerToggle?.addEventListener("change", (event) => {
    setSpeakerModeEnabled(event.target.checked);
  });
  selectors.clearActivityLogBtn?.addEventListener("click", clearActivityLog);
  selectors.copyActivityLogBtn?.addEventListener("click", copyActivityLog);
}

function bootstrap() {
  setInlinePushState("idle");
  setOverlayTalkState("idle");
  hideVoiceOverlay();
  bindGlobalErrorLogging();
  updateActivityLogUi();
  registerEvents();
  updateSearchAgentToggleUi();
  updateTtsToggleUi();
  if (selectors.talkSpeakerToggle) {
    selectors.talkSpeakerToggle.checked = state.speakerModeEnabled;
  }
  updateTalkStatusUi();
  if (state.token) {
    refreshWorkspace();
  } else {
    promptForToken(true);
  }
}

bootstrap();
