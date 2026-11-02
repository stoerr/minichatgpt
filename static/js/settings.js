import { modalRefs, selectors } from "./selectors.js";
import { state } from "./state.js";
import { getConfig } from "./api-client.js";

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

function persistVoiceEngine(value) {
  const engine = value === "browser" ? "browser" : "openai";
  state.voiceEngine = engine;
  if (engine === "browser") {
    localStorage.setItem("minichatgpt_voice_engine", "browser");
  } else {
    localStorage.removeItem("minichatgpt_voice_engine");
  }
}

function persistVoiceLanguage(value) {
  const trimmed = value.trim();
  state.voiceLanguage = trimmed;
  if (trimmed) {
    localStorage.setItem("minichatgpt_voice_language", trimmed);
  } else {
    localStorage.removeItem("minichatgpt_voice_language");
  }
}

function persistVoiceSelect(value) {
  const trimmed = (value || "").trim();
  state.voiceSelect = trimmed;
  if (trimmed) {
    localStorage.setItem("minichatgpt_voice_select", trimmed);
  } else {
    localStorage.removeItem("minichatgpt_voice_select");
  }
}

function persistTalkPause(value) {
  const parsed = parseFloat(value);
  // Clamp to the same bounds as the settings input (0–30s, step 0.5).
  const seconds = Number.isFinite(parsed)
    ? Math.min(30, Math.max(0, Math.round(parsed * 2) / 2))
    : 3;
  state.talkPauseMs = seconds;
  localStorage.setItem("minichatgpt_talk_pause_ms", String(seconds));
}

function persistPunctuationExpansion(enabled) {
  state.punctuationExpansion = !!enabled;
  if (state.punctuationExpansion) {
    localStorage.removeItem("minichatgpt_punctuation_expansion");
  } else {
    localStorage.setItem("minichatgpt_punctuation_expansion", "false");
  }
}

function persistLlmFinishPunctuation(enabled) {
  state.llmFinishPunctuation = !!enabled;
  // Default TRUE: absence of the key means enabled, so only persist "false"
  // when disabled. Mirrors persistPunctuationExpansion.
  if (state.llmFinishPunctuation) {
    localStorage.removeItem("minichatgpt_llm_finish_punctuation");
  } else {
    localStorage.setItem("minichatgpt_llm_finish_punctuation", "false");
  }
}

/**
 * Pick the voice object for the currently configured language / selection.
 * Priority: a voice explicitly chosen in the dropdown, else the first voice whose
 * language matches the language field (exact then prefix).
 */
function pickMatchedVoice(voices, lang, selectedName) {
  const normalizedLang = (lang || "").trim().toLowerCase();
  const preferred = (selectedName || "").trim();
  if (preferred) {
    const explicit = voices.find((v) => v.name === preferred);
    if (explicit) {
      return explicit;
    }
  }
  if (normalizedLang) {
    return (
      voices.find((v) => v.lang && v.lang.toLowerCase() === normalizedLang) ||
      voices.find((v) => v.lang && v.lang.toLowerCase().startsWith(normalizedLang)) ||
      null
    );
  }
  return null;
}

/**
 * Fill the browser voice dropdown with speechSynthesis voices that match the
 * language typed into the language field (e.g. "de" also matches "de-DE").
 */
function populateVoiceSelect() {
  const select = selectors.voiceSelect;
  if (!select) {
    return;
  }
  const lang = (selectors.voiceLanguageInput?.value || "").trim().toLowerCase();
  select.innerHTML = "";
  const auto = document.createElement("option");
  auto.value = "";
  auto.textContent = "Auto (match language)";
  select.appendChild(auto);

  const hasTts = typeof window !== "undefined" && "speechSynthesis" in window;
  const voices = hasTts ? speechSynthesis.getVoices() : [];
  const matches = lang
    ? voices.filter((v) => v.lang && v.lang.toLowerCase().includes(lang))
    : voices;
  matches.forEach((v) => {
    const option = document.createElement("option");
    option.value = v.name;
    option.textContent = `${v.name} (${v.lang})`;
    select.appendChild(option);
  });
  if (!voices.length) {
    select.disabled = true;
    const hint = document.createElement("option");
    hint.value = "";
    hint.textContent = "No browser voices available";
    select.appendChild(hint);
  } else {
    select.disabled = false;
  }

  // Prefer keeping whatever the dropdown currently shows, otherwise auto-select the
  // best match for the configured language so the list and preview follow the language.
  const currentValue = select.value || state.voiceSelect || "";
  const stillValid = currentValue && Array.from(select.options).some((o) => o.value === currentValue);
  if (stillValid) {
    select.value = currentValue;
    return;
  }
  const matched = pickMatchedVoice(voices, lang, state.voiceSelect || "");
  if (matched) {
    select.value = matched.name;
  }
}

/**
 * Fetch and render the active AI chat provider info (read-only display).
 * This is a server-side setting, so it is shown for information only.
 */
async function refreshAiProviderConfig() {
  const el = selectors.aiProviderConfig;
  if (!el) {
    return;
  }
  const cacheKey = state.aiConfig;
  if (cacheKey) {
    renderAiProviderConfig(cacheKey);
    return;
  }
  const config = await getConfig();
  if (!config) {
    el.textContent = "Unavailable";
    return;
  }
  state.aiConfig = config;
  renderAiProviderConfig(config);
}

function renderAiProviderConfig(config) {
  const el = selectors.aiProviderConfig;
  if (!el) {
    return;
  }
  const provider = String(config.provider || "openai");
  const model = String(config.chat_model || "?");
  const api = String(config.chat_api || "chat-completions");
  el.textContent = `${provider} · ${model} (${api})`;
}

function syncSettingsForm() {
  if (selectors.speechSystemPromptInput) {
    selectors.speechSystemPromptInput.value = state.speechSystemPrompt || "";
  }
  if (selectors.voiceEngineSelect) {
    selectors.voiceEngineSelect.value = state.voiceEngine === "browser" ? "browser" : "openai";
  }
  if (selectors.voiceLanguageInput) {
    selectors.voiceLanguageInput.value = state.voiceLanguage || "";
  }
  if (selectors.talkPauseInput) {
    selectors.talkPauseInput.value = state.talkPauseMs;
  }
  if (selectors.punctuationExpansionToggle) {
    selectors.punctuationExpansionToggle.checked = state.punctuationExpansion;
  }
  if (selectors.llmFinishPunctuationToggle) {
    selectors.llmFinishPunctuationToggle.checked = state.llmFinishPunctuation;
  }
  populateVoiceSelect();
  if (selectors.chatProviderSelect) {
    selectors.chatProviderSelect.value = state.chatProvider || "auto";
  }
  refreshAiProviderConfig();
}

/**
 * Persist the chat provider override chosen in the settings modal.
 */
function saveChatProvider() {
  if (!selectors.chatProviderSelect) {
    return;
  }
  state.chatProvider = selectors.chatProviderSelect.value || "auto";
  try {
    if (state.chatProvider === "auto") {
      localStorage.removeItem("minichatgpt_chat_provider");
    } else {
      localStorage.setItem("minichatgpt_chat_provider", state.chatProvider);
    }
  } catch (e) {
    /* storage unavailable — provider still applies for this session */
  }
}

/**
 * Speak "hallo" in the browser voice that would currently be used, so the user can
 * hear the effect of changing the language or the selected voice. No-op unless the
 * browser engine and speechSynthesis are available.
 */
function previewBrowserVoice() {
  if (typeof window === "undefined" || !("speechSynthesis" in window) || !selectors.voiceSelect) {
    return;
  }
  const voices = speechSynthesis.getVoices();
  const selectedName = selectors.voiceSelect.value || state.voiceSelect || "";
  const lang = (selectors.voiceLanguageInput?.value || "").trim();
  const voice = pickMatchedVoice(voices, lang, selectedName);
  speechSynthesis.cancel();
  const utterance = new SpeechSynthesisUtterance("hallo");
  utterance.lang = lang || getVoiceLang();
  if (voice) {
    utterance.voice = voice;
  }
  speechSynthesis.speak(utterance);
}

function getVoiceLang() {
  const raw = (state.voiceLanguage || selectors.voiceLanguageInput?.value || "").trim();
  if (raw) {
    return raw;
  }
  return (typeof navigator !== "undefined" && navigator.language) || "en";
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
  // Chrome loads speechSynthesis voices asynchronously; this first call kicks off
  // the load so getVoices() is populated once the user opens settings.
  if (typeof window !== "undefined" && "speechSynthesis" in window) {
    speechSynthesis.getVoices();
  }
}

export function registerSettingsEvents() {
  const modal = getSettingsModal();
  selectors.settingsBtn?.addEventListener("click", () => {
    syncSettingsForm();
    modal?.show();
  });
  selectors.voiceLanguageInput?.addEventListener("input", () => {
    populateVoiceSelect();
    previewBrowserVoice();
  });
  selectors.voiceSelect?.addEventListener("change", previewBrowserVoice);
  if (typeof window !== "undefined" && "speechSynthesis" in window) {
    speechSynthesis.addEventListener?.("voiceschanged", populateVoiceSelect);
  }
  selectors.settingsForm?.addEventListener("submit", (event) => {
    event.preventDefault();
    const value = selectors.speechSystemPromptInput?.value || "";
    persistSpeechPrompt(value);
    persistVoiceEngine(selectors.voiceEngineSelect?.value || "openai");
    persistVoiceLanguage(selectors.voiceLanguageInput?.value || "");
    persistVoiceSelect(selectors.voiceSelect?.value || "");
    persistTalkPause(selectors.talkPauseInput?.value || "3");
    persistPunctuationExpansion(selectors.punctuationExpansionToggle?.checked);
    persistLlmFinishPunctuation(selectors.llmFinishPunctuationToggle?.checked);
    saveChatProvider();
    modal?.hide();
  });
}
