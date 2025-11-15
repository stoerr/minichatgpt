const state = {
  token: localStorage.getItem("minichatgpt_token") || "",
  conversationId: null,
  loading: false,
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
  tokenInput: document.getElementById("tokenInput"),
  conversationList: document.getElementById("conversationList"),
  newConversationBtn: document.getElementById("newConversationBtn"),
  messageForm: document.getElementById("messageForm"),
  messageInput: document.getElementById("messageInput"),
  messageList: document.getElementById("messageList"),
  title: document.getElementById("currentConversationTitle"),
  lastUpdated: document.getElementById("lastUpdated"),
  renameBtn: document.getElementById("renameBtn"),
};

function setToken(value) {
  state.token = value;
  selectors.tokenInput.value = value;
  if (value) {
    localStorage.setItem("minichatgpt_token", value);
  } else {
    localStorage.removeItem("minichatgpt_token");
  }
}

async function apiRequest(path, options = {}) {
  if (!state.token) {
    throw new Error("Set the access token first.");
  }

  const headers = new Headers(options.headers || {});
  headers.set("X-APP-TOKEN", state.token);
  if (!headers.has("Content-Type") && options.body) {
    headers.set("Content-Type", "application/json");
  }

  const response = await fetch(`/api${path}`, {
    ...options,
    headers,
  });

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

  return response.json();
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

async function sendMessage(event) {
  event.preventDefault();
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

function registerEvents() {
  selectors.tokenInput.addEventListener("change", (event) => {
    setToken(event.target.value.trim());
    if (state.token) {
      loadConversations();
    }
  });
  selectors.newConversationBtn.addEventListener("click", prepareNewConversation);
  selectors.messageForm.addEventListener("submit", sendMessage);
  selectors.renameBtn.addEventListener("click", renameConversation);
}

function bootstrap() {
  setToken(state.token);
  registerEvents();
  if (state.token) {
    loadConversations();
  }
}

bootstrap();
