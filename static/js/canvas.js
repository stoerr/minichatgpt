import { apiRequest } from "./api-client.js";
import { alertAndLogError } from "./activity-log.js";
import { selectors } from "./selectors.js";
import { state } from "./state.js";
import { startDictationForTarget } from "./voice-controls.js";

const CANVAS_ENABLED_KEY = "minichatgpt_canvas_enabled";
const CANVAS_AI_EDIT_KEY = "minichatgpt_canvas_ai_edit";
const CANVAS_SAVE_DELAY_MS = 600;

let saveTimer = null;

function updateCanvasLayout() {
  if (!selectors.canvasChatLayout) {
    return;
  }
  selectors.canvasChatLayout.classList.toggle("canvas-disabled", !state.canvasEnabled);
  if (selectors.canvasEditor) {
    selectors.canvasEditor.disabled = !state.canvasEnabled;
  }
  if (selectors.canvasDictateBtn) {
    selectors.canvasDictateBtn.disabled = !state.canvasEnabled;
  }
}

function updateCanvasToggles() {
  if (selectors.canvasToggle) {
    selectors.canvasToggle.checked = !!state.canvasEnabled;
  }
  if (selectors.canvasAiToggle) {
    selectors.canvasAiToggle.checked = !!state.canvasAiEditEnabled;
  }
}

function setCanvasEnabled(enabled, { persist = true } = {}) {
  state.canvasEnabled = !!enabled;
  if (persist) {
    localStorage.setItem(CANVAS_ENABLED_KEY, state.canvasEnabled ? "true" : "false");
  }
  updateCanvasLayout();
  updateCanvasToggles();
}

function updateUndoButton() {
  if (!selectors.canvasUndoBtn) return;
  selectors.canvasUndoBtn.disabled = !state.canvasUndoMarkdown;
}

function setCanvasValue(markdown) {
  state.canvasMarkdown = markdown || "";
  if (selectors.canvasEditor && selectors.canvasEditor.value !== state.canvasMarkdown) {
    selectors.canvasEditor.value = state.canvasMarkdown;
  }
}

async function saveCanvasNow(markdownOverride) {
  if (!state.conversationId) {
    return;
  }
  try {
    await apiRequest(`/conversations/${state.conversationId}/canvas`, {
      method: "PUT",
      body: JSON.stringify({
        canvas_markdown: markdownOverride ?? state.canvasMarkdown,
      }),
    });
  } catch (error) {
    alertAndLogError(error, "Failed to save canvas");
  }
}

function scheduleCanvasSave() {
  if (!state.conversationId) {
    return;
  }
  if (saveTimer) {
    clearTimeout(saveTimer);
  }
  saveTimer = setTimeout(() => {
    saveTimer = null;
    void saveCanvasNow();
  }, CANVAS_SAVE_DELAY_MS);
}

function handleCanvasInput() {
  if (!selectors.canvasEditor) return;
  state.canvasMarkdown = selectors.canvasEditor.value;
  state.canvasUndoMarkdown = null;
  updateUndoButton();
  scheduleCanvasSave();
}

function handleCanvasToggle(event) {
  setCanvasEnabled(!!event.target.checked);
}

function handleCanvasAiToggle(event) {
  state.canvasAiEditEnabled = !!event.target.checked;
  localStorage.setItem(CANVAS_AI_EDIT_KEY, state.canvasAiEditEnabled ? "true" : "false");
}

async function handleCanvasUndo() {
  if (!state.canvasUndoMarkdown) {
    return;
  }
  const previous = state.canvasUndoMarkdown;
  state.canvasUndoMarkdown = null;
  updateUndoButton();
  setCanvasValue(previous);
  await saveCanvasNow(previous);
}

async function handleCanvasDictation() {
  if (!selectors.canvasEditor) {
    return;
  }
  await startDictationForTarget({
    input: selectors.canvasEditor,
    button: selectors.canvasDictateBtn,
  });
}

export function initializeCanvasUi() {
  updateCanvasLayout();
  updateCanvasToggles();
  updateUndoButton();

  selectors.canvasToggle?.addEventListener("change", handleCanvasToggle);
  selectors.canvasAiToggle?.addEventListener("change", handleCanvasAiToggle);
  selectors.canvasUndoBtn?.addEventListener("click", handleCanvasUndo);
  selectors.canvasEditor?.addEventListener("input", handleCanvasInput);
  selectors.canvasDictateBtn?.addEventListener("click", handleCanvasDictation);
}

export function loadCanvasFromConversation(conversation) {
  const markdown = conversation?.canvas_markdown || "";
  if (saveTimer) {
    clearTimeout(saveTimer);
    saveTimer = null;
  }
  setCanvasEnabled(Boolean(markdown.trim()));
  setCanvasValue(markdown);
  state.canvasUndoMarkdown = null;
  updateUndoButton();
}

export function resetCanvasForNewConversation() {
  if (saveTimer) {
    clearTimeout(saveTimer);
    saveTimer = null;
  }
  setCanvasEnabled(false);
  setCanvasValue("");
  state.canvasUndoMarkdown = null;
  updateUndoButton();
}

export function applyCanvasFromChatResponse(payload) {
  const markdown = payload?.canvas_markdown ?? "";
  const updatedBy = payload?.canvas_updated_by ?? null;
  if (markdown !== state.canvasMarkdown) {
    if (updatedBy === "assistant") {
      state.canvasUndoMarkdown = state.canvasMarkdown;
    } else {
      state.canvasUndoMarkdown = null;
    }
    setCanvasValue(markdown);
    updateUndoButton();
  }
}
