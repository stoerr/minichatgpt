import { apiRequest } from "./api-client.js";
import { state } from "./state.js";
import { logError } from "./activity-log.js";
import { selectors } from "./selectors.js";

const AGENT_DEFINITIONS = [
  {
    id: "critic",
    icon: "🧐",
    name: "Critic",
    systemPrompt:
      "You are a critical thinking assistant monitoring a chat conversation. " +
      "Identify any logical fallacies, incorrect assumptions, unclear reasoning, or areas where the assistant or user could think more clearly. " +
      "Be concise and specific. If you find nothing problematic, reply with exactly: OK",
  },
  {
    id: "ideas",
    icon: "💡",
    name: "Idea Sparker",
    systemPrompt:
      "You are a creative assistant monitoring a chat conversation. " +
      "Suggest one novel, unexplored angle, question, or next step relevant to the discussion. " +
      "Be concise. If the conversation is just starting or you have nothing meaningful to add, reply with exactly: OK",
  },
  {
    id: "facts",
    icon: "⚠️",
    name: "Fact Checker",
    systemPrompt:
      "You are a fact-checking assistant monitoring a chat conversation. " +
      "Identify specific factual claims that should be verified or challenged. " +
      "Be concise and cite the claim. If there are no factual claims to check, reply with exactly: OK",
  },
];

const agentState = {};
for (const def of AGENT_DEFINITIONS) {
  agentState[def.id] = { message: null, pending: false };
}

export function initializeAgentsUi() {
  renderAgentsBar();
}

function renderAgentsBar() {
  const bar = selectors.agentsBar;
  if (!bar) return;

  const hasConversation = !!state.conversationId;
  if (!hasConversation) {
    bar.classList.add("d-none");
    return;
  }

  bar.classList.remove("d-none");
  bar.innerHTML = "";

  for (const def of AGENT_DEFINITIONS) {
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
      btn.addEventListener("click", () => showAgentMessage(def));
    } else {
      btn.className = "btn btn-sm btn-outline-secondary";
      btn.title = def.name;
      btn.textContent = def.icon;
    }

    bar.appendChild(btn);
  }
}

function showAgentMessage(def) {
  const s = agentState[def.id];
  if (!s.message) return;
  alert(`${def.icon} ${def.name}:\n\n${s.message}`);
  s.message = null;
  renderAgentsBar();
}

export async function notifyAgentsOfNewMessages(messages) {
  if (!messages || messages.length < 2) return;

  const messageFilter = messages.map((m) => ({
    role: m.role || "user",
    content: m.content || "",
  }));

  await Promise.all(AGENT_DEFINITIONS.map((def) => runAgent(def, messageFilter)));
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
        system_prompt: def.systemPrompt,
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
  for (const def of AGENT_DEFINITIONS) {
    agentState[def.id] = { message: null, pending: false };
  }
  renderAgentsBar();
}
