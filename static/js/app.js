const state = {
  token: localStorage.getItem("minichatgpt_token") || "",
  conversationId: null,
  loading: false,
  recording: false,
  mediaRecorder: null,
  audioChunks: [],
  ttsEnabled: localStorage.getItem("minichatgpt_tts_enabled") === "true",
  ttsAudio: null,
  ttsAudioUrl: null,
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
  messageForm: document.getElementById("messageForm"),
  messageInput: document.getElementById("messageInput"),
  messageList: document.getElementById("messageList"),
  title: document.getElementById("currentConversationTitle"),
  lastUpdated: document.getElementById("lastUpdated"),
  renameBtn: document.getElementById("renameBtn"),
  changeTokenBtn: document.getElementById("changeTokenBtn"),
  deleteBtn: document.getElementById("deleteBtn"),
  speechBtn: document.getElementById("speechBtn"),
  compactBtn: document.getElementById("compactBtn"),
  ttsToggle: document.getElementById("ttsToggle"),
};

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
    loadConversations();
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

function updateTtsToggleUi() {
  if (selectors.ttsToggle) {
    selectors.ttsToggle.checked = !!state.ttsEnabled;
  }
}

function stopTtsPlayback() {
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

async function maybeSpeakAssistantReply(text) {
  if (!state.ttsEnabled) return;
  const trimmed = (text || "").trim();
  if (!trimmed) return;
  try {
    const audio = await apiRequest(
      "/tts",
      {
        method: "POST",
        body: JSON.stringify({ text: trimmed }),
      },
      "binary"
    );
    stopTtsPlayback();
    const blob = new Blob([audio.buffer], { type: audio.contentType });
    const url = URL.createObjectURL(blob);
    const playback = new Audio();
    playback.src = url;
    const cleanup = () => {
      if (state.ttsAudio === playback) {
        stopTtsPlayback();
      }
    };
    playback.addEventListener("ended", cleanup, { once: true });
    playback.addEventListener("error", cleanup, { once: true });
    state.ttsAudio = playback;
    state.ttsAudioUrl = url;
    const playPromise = playback.play();
    if (playPromise && typeof playPromise.then === "function") {
      playPromise.catch((error) => {
        console.error("TTS playback failed", error);
        cleanup();
      });
    }
  } catch (error) {
    console.error("Text-to-speech failed", error);
  }
}

function renderConversationList(conversations = []) {
  selectors.conversationList.innerHTML = "";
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

function renderMessages(messages = []) {
  selectors.messageList.innerHTML = "";
  if (!messages.length) {
    selectors.messageList.innerHTML = '<div class="text-muted">No messages yet.</div>';
    return;
  }
  messages.forEach((msg) => {
    const wrapper = document.createElement("div");
    wrapper.className = `chat-message ${msg.role}`;
    wrapper.innerHTML = `
      <div class="fw-semibold text-capitalize">${msg.role}</div>
      <div class="mt-1">${escapeHtml(msg.content).replace(/\n/g, "<br>")}</div>
      <time>${new Date(msg.created_at).toLocaleString()}</time>
    `;
    selectors.messageList.appendChild(wrapper);
  });
  selectors.messageList.scrollTop = selectors.messageList.scrollHeight;
}

async function loadConversations() {
  try {
    const data = await apiRequest("/conversations");
    renderConversationList(data);
  } catch (error) {
    console.error(error);
  }
}

async function selectConversation(conversationId) {
  try {
    const convo = await apiRequest(`/conversations/${conversationId}`);
    state.conversationId = conversationId;
    selectors.title.textContent = convo.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(convo.updated_at).toLocaleString()}`;
    renderMessages(convo.messages);
    await loadConversations();
  } catch (error) {
    alert(error.message);
  }
}

async function submitMessage() {
  if (state.loading) return;
  const message = selectors.messageInput.value.trim();
  if (!message) return;

  state.loading = true;
  selectors.messageInput.value = "";

  try {
    const payload = await apiRequest("/chat", {
      method: "POST",
      body: JSON.stringify({
        conversation_id: state.conversationId,
        message,
      }),
    });
    state.conversationId = payload.conversation_id;
    renderMessages(payload.messages);
    selectors.title.textContent = payload.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(payload.updated_at).toLocaleString()}`;
    maybeSpeakAssistantReply(payload.reply);
    await loadConversations();
  } catch (error) {
    alert(error.message);
  } finally {
    state.loading = false;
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
    alert(error.message);
  }
}

function prepareNewConversation() {
  state.conversationId = null;
  selectors.title.textContent = "Start chatting";
  selectors.lastUpdated.textContent = "New conversation";
  renderMessages([]);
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
    alert(error.message);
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
    alert(error.message);
  }
}

function resetSpeechButton() {
  state.recording = false;
  state.mediaRecorder = null;
  state.audioChunks = [];
  selectors.speechBtn.disabled = false;
  selectors.speechBtn.textContent = "🎤 Speech";
  selectors.speechBtn.classList.remove("btn-danger");
}

async function uploadTranscript(blob) {
  if (!blob || !blob.size) {
    alert("Recording was empty.");
    return;
  }
  const formData = new FormData();
  formData.append("file", blob, "speech.webm");
  if (state.conversationId) {
    formData.append("conversation_id", state.conversationId);
  }
  selectors.speechBtn.disabled = true;
  selectors.speechBtn.textContent = "Transcribing...";
  try {
    const response = await apiRequest("/transcribe", {
      method: "POST",
      body: formData,
    });
    selectors.messageInput.value = response.transcript || "";
    selectors.messageInput.focus();
  } catch (error) {
    alert(error.message);
  } finally {
    resetSpeechButton();
  }
}

function stopRecording() {
  if (state.mediaRecorder) {
    state.mediaRecorder.stop();
  }
}

async function handleSpeechButton() {
  if (state.recording) {
    selectors.speechBtn.textContent = "Processing...";
    selectors.speechBtn.disabled = true;
    stopRecording();
    return;
  }
  if (typeof MediaRecorder === "undefined" || !navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
    alert("Speech capture is not supported in this browser.");
    return;
  }
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    state.audioChunks = [];
    state.mediaRecorder = new MediaRecorder(stream);
    state.mediaRecorder.ondataavailable = (event) => {
      if (event.data.size > 0) {
        state.audioChunks.push(event.data);
      }
    };
    state.mediaRecorder.onstop = () => {
      stream.getTracks().forEach((track) => track.stop());
      state.recording = false;
      const blob = new Blob(state.audioChunks, {
        type: state.mediaRecorder.mimeType || "audio/webm",
      });
      uploadTranscript(blob);
    };
    state.recording = true;
    selectors.speechBtn.textContent = "Stop";
    selectors.speechBtn.classList.add("btn-danger");
    state.mediaRecorder.start();
  } catch (error) {
    console.error(error);
    alert("Unable to access microphone.");
    resetSpeechButton();
  }
}

function registerEvents() {
  selectors.newConversationBtn.addEventListener("click", prepareNewConversation);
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
  selectors.renameBtn.addEventListener("click", renameConversation);
  selectors.deleteBtn.addEventListener("click", deleteConversation);
  selectors.speechBtn.addEventListener("click", handleSpeechButton);
  selectors.compactBtn.addEventListener("click", compactConversation);
  if (selectors.ttsToggle) {
    selectors.ttsToggle.addEventListener("change", (event) => {
      setTtsEnabled(event.target.checked);
    });
  }
}

function bootstrap() {
  registerEvents();
  updateTtsToggleUi();
  if (state.token) {
    loadConversations();
  } else {
    promptForToken(true);
  }
}

bootstrap();
