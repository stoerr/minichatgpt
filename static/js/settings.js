import { modalRefs, selectors } from "./selectors.js";
import { state } from "./state.js";

function getSettingsModal() {
  if (!selectors.settingsModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.settings) {
    modalRefs.settings = new window.bootstrap.Modal(selectors.settingsModal);
  }
  return modalRefs.settings;
}

function persistSpeechPrompt(value) {
  const trimmed = value.trim();
  state.speechSystemPrompt = trimmed;
  if (trimmed) {
    localStorage.setItem("minichatgpt_speech_system_prompt", trimmed);
  } else {
    localStorage.removeItem("minichatgpt_speech_system_prompt");
  }
}

function syncSettingsForm() {
  if (selectors.speechSystemPromptInput) {
    selectors.speechSystemPromptInput.value = state.speechSystemPrompt || "";
  }
}

function isTalkOverlayActive() {
  return !!(selectors.talkOverlay && !selectors.talkOverlay.hidden);
}

export function shouldApplySpeechPrompt() {
  if (!(state.speechSystemPrompt || "").trim()) {
    return false;
  }
  return !!(state.ttsEnabled || isTalkOverlayActive());
}

export function getSpeechSystemPromptForRequest() {
  return shouldApplySpeechPrompt() ? (state.speechSystemPrompt || "").trim() : "";
}

export function initializeSettingsUi() {
  syncSettingsForm();
}

export function registerSettingsEvents() {
  const modal = getSettingsModal();
  selectors.settingsBtn?.addEventListener("click", () => {
    syncSettingsForm();
    modal?.show();
  });
  selectors.settingsForm?.addEventListener("submit", (event) => {
    event.preventDefault();
    const value = selectors.speechSystemPromptInput?.value || "";
    persistSpeechPrompt(value);
    modal?.hide();
  });
}
