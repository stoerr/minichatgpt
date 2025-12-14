import { apiRequest } from "./api-client.js";
import { alertAndLogError, logError, logEvent } from "./activity-log.js";
import { selectors } from "./selectors.js";
import { state } from "./state.js";
import { describeCaptureConfig, getLogSnippet, splitTextIntoSentences } from "./utils.js";

let voiceSendHandler = null;
let interruptHandler = null;

export function setVoiceChatHandlers({ onSendMessage, onInterruptConversation } = {}) {
  voiceSendHandler = typeof onSendMessage === "function" ? onSendMessage : null;
  interruptHandler = typeof onInterruptConversation === "function" ? onInterruptConversation : null;
}

function updateTtsToggleUi() {
  if (selectors.ttsToggle) {
    selectors.ttsToggle.checked = !!state.ttsEnabled;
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
        state.ttsSpokenPrefix = state.ttsSpokenPrefix ? `${state.ttsSpokenPrefix} ${currentSentence}` : currentSentence;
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

export async function maybeSpeakAssistantReply(text, force = false) {
  const talkOverlayActive = isTalkOverlayActive();
  if (!force && !state.ttsEnabled && !talkOverlayActive) return;
  const trimmed = (text || "").trim();
  if (!trimmed) return;
  stopTtsPlayback();
  const sentences = splitTextIntoSentences(trimmed);
  playTtsSentences(sentences);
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
  if (desired && (!supportsTalkRecognition() || typeof MediaRecorder === "undefined" || !navigator.mediaDevices)) {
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
  const selectionStart = typeof input?.selectionStart === "number" ? input.selectionStart : existingValue.length;
  const selectionEnd = typeof input?.selectionEnd === "number" ? input.selectionEnd : selectionStart;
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
      const needsSpaceBefore = beforeCursor && !/\\s$/.test(beforeCursor);
      if (needsSpaceBefore && !/^\\s/.test(transcript)) {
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
      logEvent(snippet ? `Talk mode transcript: \"${snippet}\"` : "Talk mode transcript received");
      const overlayActive = state.talkModeEnabled && selectors.talkOverlay && !selectors.talkOverlay.hidden;
      if (overlayActive) {
        if (state.loading) {
          logEvent("Talk mode transcript ready but waiting for current reply to finish", "warn");
          return;
        }
        selectors.messageInput.value = "";
        if (!voiceSendHandler) {
          logError("Voice send handler not configured", new Error("missing handler"));
          return;
        }
        await voiceSendHandler(transcript);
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

async function handleTalkInterruptionThreshold() {
  if (state.talkInterruptionSent) return;
  if (!isAssistantSpeaking()) return;
  state.talkInterruptionSent = true;
  logEvent("Talk mode: interrupting assistant after 2s of speech");
  stopTtsPlayback(true);
  const spokenText = (state.ttsSpokenPrefix || "").trim();
  if (!spokenText) {
    stopTtsPlayback();
    return;
  }
  if (!interruptHandler) {
    logError("Interrupt handler not configured", new Error("missing handler"));
    return;
  }
  try {
    await interruptHandler(spokenText);
  } catch (error) {
    logError("Failed to interrupt assistant playback", error);
  }
}

function isAssistantSpeaking() {
  return !!(state.ttsAudio && state.ttsSpeaking);
}

function maybePauseTalkModeForTts() {
  const shouldPause = state.talkModeEnabled && state.speakerModeEnabled && (isAssistantSpeaking() || state.ttsSpeaking);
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
  const selectionStart = typeof options.selectionStart === "number" ? options.selectionStart : beforeCursor.length;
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
      const needsSpaceBefore = beforeCursor && !/\\s$/.test(beforeCursor);
      if (needsSpaceBefore && !/^\\s/.test(transcript)) {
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
      if (!voiceSendHandler) {
        logError("Voice send handler not configured", new Error("missing handler"));
        return;
      }
      await voiceSendHandler(trimmed);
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
      snippet ? `Transcript received (${contextLabel}): \"${snippet}\"` : `Transcript received (${contextLabel})`,
      "success"
    );
  } catch (error) {
    alertAndLogError(error, "Transcription failed");
    config?.onError?.(error);
  } finally {
    config?.onUploadEnd?.();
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
  const selectionStart = typeof input?.selectionStart === "number" ? input.selectionStart : existingValue.length;
  const selectionEnd = typeof input?.selectionEnd === "number" ? input.selectionEnd : selectionStart;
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

export function registerVoiceEvents() {
  selectors.speechBtn.addEventListener("click", handleSpeechButton);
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
}

export function initializeVoiceUi() {
  setInlinePushState("idle");
  setOverlayTalkState("idle");
  hideVoiceOverlay();
  updateTtsToggleUi();
  if (selectors.talkSpeakerToggle) {
    selectors.talkSpeakerToggle.checked = state.speakerModeEnabled;
  }
  updateTalkStatusUi();
}

