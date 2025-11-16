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
  captureConfig: null,
  overlayVisible: false,
  talkModeEnabled: false,
  talkQueue: [],
  speechRecognition: null,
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
  pushToTalkBtn: document.getElementById("pushToTalkBtn"),
  voiceModeBtn: document.getElementById("voiceModeBtn"),
  voiceOverlay: document.getElementById("voiceOverlay"),
  voiceTalkBtn: document.getElementById("voiceTalkBtn"),
  voiceExitBtn: document.getElementById("voiceExitBtn"),
  talkModeBtn: document.getElementById("talkModeBtn"),
  talkOverlay: document.getElementById("talkOverlay"),
  talkStatusText: document.getElementById("talkStatusText"),
  talkExitBtn: document.getElementById("talkExitBtn"),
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

async function maybeSpeakAssistantReply(text, force = false) {
  if (!force && !state.ttsEnabled) return;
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

async function sendChatMessage(message) {
  if (state.loading) {
    return false;
  }
  const trimmed = (message || "").trim();
  if (!trimmed) {
    return false;
  }
  state.loading = true;
  try {
    const payload = await apiRequest("/chat", {
      method: "POST",
      body: JSON.stringify({
        conversation_id: state.conversationId,
        message: trimmed,
      }),
    });
    state.conversationId = payload.conversation_id;
    renderMessages(payload.messages);
    selectors.title.textContent = payload.title;
    selectors.lastUpdated.textContent = `Updated ${new Date(payload.updated_at).toLocaleString()}`;
    maybeSpeakAssistantReply(payload.reply, state.overlayVisible || state.talkModeEnabled);
    await loadConversations();
    return true;
  } catch (error) {
    alert(error.message);
    return false;
  } finally {
    state.loading = false;
    processTalkQueue();
  }
}

async function processTalkQueue() {
  if (state.loading) {
    return;
  }
  if (!state.talkQueue.length) {
    if (state.talkModeEnabled) {
      updateTalkOverlayState("Listening...", "active");
    }
    return;
  }
  const next = state.talkQueue.shift();
  if (!next) {
    return;
  }
  await sendChatMessage(next, { fromQueue: true });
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
  if (state.recording && state.captureConfig?.context === "overlay") {
    stopRecordingSession();
  }
}

function supportsTalkMode() {
  return typeof window !== "undefined" && ("SpeechRecognition" in window || "webkitSpeechRecognition" in window);
}

function updateTalkOverlayState(statusText, visualState) {
  if (selectors.talkStatusText && statusText) {
    selectors.talkStatusText.textContent = statusText;
  }
  if (!selectors.talkOverlay) {
    return;
  }
  selectors.talkOverlay.classList.remove("active", "processing");
  if (visualState) {
    selectors.talkOverlay.classList.add(visualState);
  }
}

function showTalkOverlay() {
  if (!selectors.talkOverlay) return;
  selectors.talkOverlay.hidden = false;
  updateTalkOverlayState("Listening for you...", "active");
}

function hideTalkOverlay() {
  if (!selectors.talkOverlay) return;
  selectors.talkOverlay.hidden = true;
  selectors.talkOverlay.classList.remove("active", "processing");
}

function updateTalkModeButton() {
  if (!selectors.talkModeBtn) return;
  const btn = selectors.talkModeBtn;
  if (state.talkModeEnabled) {
    btn.classList.remove("btn-outline-success");
    btn.classList.add("btn-success");
    btn.textContent = "Talk Mode (On)";
  } else {
    btn.classList.add("btn-outline-success");
    btn.classList.remove("btn-success");
    btn.textContent = "Talk Mode";
  }
}

function enableTalkMode() {
  if (state.talkModeEnabled) {
    return;
  }
  if (!supportsTalkMode()) {
    alert("Talk Mode is not supported in this browser.");
    return;
  }
  state.talkModeEnabled = true;
  showTalkOverlay();
  updateTalkModeButton();
  startSpeechRecognitionLoop();
}

function disableTalkMode() {
  if (!state.talkModeEnabled) {
    return;
  }
  state.talkModeEnabled = false;
  hideTalkOverlay();
  updateTalkModeButton();
  if (state.speechRecognition) {
    try {
      state.speechRecognition.onresult = null;
      state.speechRecognition.stop();
    } catch (error) {
      console.warn("Failed to stop speech recognition", error);
    }
    state.speechRecognition = null;
  }
  state.talkQueue = [];
}

function startSpeechRecognitionLoop() {
  if (typeof window === "undefined") {
    return;
  }
  const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!Recognition) {
    alert("Speech recognition is unavailable.");
    disableTalkMode();
    return;
  }
  const recognition = new Recognition();
  recognition.continuous = true;
  recognition.interimResults = true;
  recognition.lang = navigator.language || "en-US";
  recognition.maxAlternatives = 1;

  recognition.onstart = () => updateTalkOverlayState("Listening for you...", "active");
  recognition.onaudiostart = () => {
    stopTtsPlayback();
    updateTalkOverlayState("Listening...", "active");
  };
  recognition.onspeechstart = () => {
    stopTtsPlayback();
    updateTalkOverlayState("Listening...", "active");
  };
  recognition.onspeechend = () => updateTalkOverlayState("Processing...", "processing");
  recognition.onend = () => {
    if (!state.talkModeEnabled) {
      return;
    }
    try {
      recognition.start();
    } catch (error) {
      console.error("Unable to restart Talk Mode", error);
      setTimeout(() => {
        if (state.talkModeEnabled && state.speechRecognition === recognition) {
          state.speechRecognition = null;
          startSpeechRecognitionLoop();
        }
      }, 1500);
    }
  };
  recognition.onerror = (event) => {
    console.error("Speech recognition error", event);
    if (!state.talkModeEnabled) {
      return;
    }
    updateTalkOverlayState(`Speech error: ${event.error || "unknown"}`, "processing");
  };
  recognition.onresult = (event) => {
    let finalText = "";
    for (let i = event.resultIndex; i < event.results.length; i += 1) {
      const result = event.results[i];
      if (result.isFinal && result[0]) {
        finalText += `${result[0].transcript.trim()} `;
      }
    }
    finalText = finalText.trim();
    if (finalText) {
      handleTalkTranscript(finalText);
    }
  };

  state.speechRecognition = recognition;
  try {
    recognition.start();
  } catch (error) {
    console.error("Unable to start speech recognition", error);
    disableTalkMode();
  }
}

async function handleTalkTranscript(text) {
  if (!state.talkModeEnabled) {
    return;
  }
  const trimmed = text.trim();
  if (!trimmed) {
    updateTalkOverlayState("Listening...", "active");
    return;
  }
  if (state.loading) {
    state.talkQueue.push(trimmed);
    updateTalkOverlayState("Waiting for assistant...", "processing");
    return;
  }
  updateTalkOverlayState("Sending...", "processing");
  const sent = await sendChatMessage(trimmed);
  if (!sent) {
    state.talkQueue.push(trimmed);
    updateTalkOverlayState("Waiting for assistant...", "processing");
  } else if (!state.talkQueue.length) {
    updateTalkOverlayState("Listening...", "active");
  }
}

function buildDictationConfig() {
  return {
    mode: "dictation",
    context: "dictation",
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
      selectors.messageInput.value = text || "";
      selectors.messageInput.focus();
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
    onRecordingStart: () => setState("recording"),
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
    if (captureConfig.requestedStop) {
      stopRecordingSession();
    }
    return true;
  } catch (error) {
    console.error(error);
    state.captureConfig = null;
    captureConfig.onError?.(error);
    alert("Unable to access microphone.");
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
    config?.onError?.(new Error("empty"));
    config?.onUploadEnd?.();
    return;
  }
  config?.onUploadStart?.();
  const formData = new FormData();
  formData.append("file", blob, "speech.webm");
  if (state.conversationId) {
    formData.append("conversation_id", state.conversationId);
  }
  try {
    const response = await apiRequest("/transcribe", {
      method: "POST",
      body: formData,
    });
    const transcript = response.transcript || "";
    await config?.onTranscript?.(transcript);
  } catch (error) {
    alert(error.message);
    config?.onError?.(error);
  } finally {
    config?.onUploadEnd?.();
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
    const timestamp = escapeHtml(new Date(msg.created_at).toLocaleString());
    wrapper.innerHTML = `
      <div class="chat-message-header">
        <div class="fw-semibold text-capitalize">${msg.role}</div>
        <time>${timestamp}</time>
      </div>
      <div class="mt-1">${escapeHtml(msg.content).replace(/\n/g, "<br>")}</div>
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
  selectors.messageInput.value = "";
  await sendChatMessage(message);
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
  const started = await startRecordingSession(buildDictationConfig());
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
  registerPushToTalkButton(selectors.pushToTalkBtn, "inline");
  registerPushToTalkButton(selectors.voiceTalkBtn, "overlay");
  selectors.voiceModeBtn?.addEventListener("click", showVoiceOverlay);
  selectors.voiceExitBtn?.addEventListener("click", hideVoiceOverlay);
  selectors.talkModeBtn?.addEventListener("click", () => {
    if (state.talkModeEnabled) {
      disableTalkMode();
    } else {
      enableTalkMode();
    }
  });
  selectors.talkExitBtn?.addEventListener("click", disableTalkMode);
}

function bootstrap() {
  setInlinePushState("idle");
  setOverlayTalkState("idle");
  hideVoiceOverlay();
  hideTalkOverlay();
  updateTalkModeButton();
  registerEvents();
  updateTtsToggleUi();
  if (state.token) {
    loadConversations();
  } else {
    promptForToken(true);
  }
}

bootstrap();
