import { apiRequest } from "./api-client.js";
import { alertAndLogError, logError, logEvent } from "./activity-log.js";
import { combineInterimSlots, expandPunctuationWords } from "./interim-fold.js";
import { selectors } from "./selectors.js";
import { state } from "./state.js";
import { describeCaptureConfig, getLogSnippet, splitTextIntoSentences } from "./utils.js";

let voiceSendHandler = null;
let interruptHandler = null;
const IS_ANDROID =
  typeof navigator !== "undefined" && /Android/i.test(navigator.userAgent || "");
const TALK_VAD_SAMPLE_RATE = 16000;
const TALK_VAD_FRAME_MS = 20;
const TALK_VAD_FRAME_SIZE = Math.round((TALK_VAD_SAMPLE_RATE * TALK_VAD_FRAME_MS) / 1000);
const TALK_VAD_SPEECH_FRAMES_TO_START = 2;
const TALK_VAD_MIN_RECORD_MS = 350;
const TALK_VAD_SPEAKING_UI_DELAY_MS = 2000;
const TALK_VAD_SILENCE_TIMEOUT_MS = 3000;
const TALK_TTS_COOLDOWN_MS = 800;
// RMS noise floor for VAD frames, in the [-1,1] float range, below which a frame is
// treated as silence regardless of what the WebRTC GMM labels it. Guards against the
// assistant's own (echoed, filtered) TTS audio being classified as user "speech" and
// triggering spurious barge-ins or empty recordings.
const TALK_VAD_MIN_FRAME_RMS = 0.01;

export function isBrowserVoiceEnabled() {
  return state.voiceEngine === "browser";
}

function browserSupportsStt() {
  return typeof window !== "undefined" && (window.SpeechRecognition || window.webkitSpeechRecognition);
}

function browserSupportsTts() {
  return typeof window !== "undefined" && "speechSynthesis" in window;
}

/**
 * Normalize the configured voice language to a BCP-47 tag the Web Speech API
 * accepts (e.g. "en", "de", "en-US"). Falls back to the browser's language.
 */
function getVoiceLang() {
  const raw = (state.voiceLanguage || "").trim();
  if (raw) {
    return raw;
  }
  const navLang = (typeof navigator !== "undefined" && navigator.language) || "en";
  return navLang || "en";
}

/**
 * Pick the browser text-to-speech voice: an explicitly selected voice (from the
 * settings dropdown) if it still exists, otherwise the first voice whose language
 * matches the configured language.
 */
function getBrowserTtsVoice() {
  if (typeof window === "undefined" || !("speechSynthesis" in window)) {
    return null;
  }
  const voices = speechSynthesis.getVoices();
  const selected = (state.voiceSelect || "").trim();
  if (selected) {
    const explicit = voices.find((v) => v.name === selected);
    if (explicit) {
      return explicit;
    }
  }
  const lang = getVoiceLang().toLowerCase();
  return (
    voices.find((v) => v.lang && v.lang.toLowerCase() === lang) ||
    voices.find((v) => v.lang && v.lang.toLowerCase().startsWith(lang)) ||
    null
  );
}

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
  if (state.ttsUtterance && typeof speechSynthesis !== "undefined") {
    speechSynthesis.cancel();
  }
  state.ttsAudio = null;
  state.ttsAudioUrl = null;
  state.ttsUtterance = null;
  state.ttsSessionId = null;
  state.ttsSpeaking = false;
  state.ttsStartedAt = 0;
  talkTtsCooldownUntil = Date.now() + TALK_TTS_COOLDOWN_MS;
  if (talkTtsResumeTimer) {
    clearTimeout(talkTtsResumeTimer);
    talkTtsResumeTimer = null;
  }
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
  const useBrowser = isBrowserVoiceEnabled();
  if (useBrowser && !browserSupportsTts()) {
    logError("Text-to-speech failed", new Error("speechSynthesis not supported"));
    return;
  }
  const sessionId =
    typeof crypto !== "undefined" && crypto.randomUUID ? crypto.randomUUID() : String(Date.now());
  state.ttsSessionId = sessionId;
  state.ttsSpokenPrefix = "";
  state.ttsSpeaking = false;
  state.ttsStartedAt = 0;
  state.ttsUtterance = null;

  const speakSentence = (utterance, onEnd) => {
    utterance.addEventListener("end", onEnd, { once: true });
    utterance.addEventListener("error", onEnd, { once: true });
    speechSynthesis.cancel();
    speechSynthesis.speak(utterance);
  };

  const playSentence = async (index) => {
    if (state.ttsSessionId !== sessionId) {
      return;
    }
    if (index >= sentences.length) {
      stopTtsPlayback();
      return;
    }
    const text = (sentences[index] || "").trim();
    if (!text) {
      playSentence(index + 1);
      return;
    }

    let segment;
    if (useBrowser) {
      const utterance = new SpeechSynthesisUtterance(text);
      utterance.lang = getVoiceLang();
      const voice = getBrowserTtsVoice();
      if (voice) {
        utterance.voice = voice;
      }
      utterance.rate = 1;
      utterance.pitch = 1;
      segment = { utterance };
    } else {
      try {
        segment = await createTtsAudioForText(text);
      } catch (error) {
        console.error("Text-to-speech failed", error);
        logError("Text-to-speech failed", error);
        stopTtsPlayback();
        return;
      }
    }
    if (!segment || state.ttsSessionId !== sessionId) {
      if (segment?.url) {
        URL.revokeObjectURL(segment.url);
      }
      return;
    }

    const finishSentence = () => {
      state.ttsSpokenPrefix = state.ttsSpokenPrefix ? `${state.ttsSpokenPrefix} ${text}` : text;
      if (state.ttsSessionId === sessionId) {
        playSentence(index + 1);
      }
    };

    if (useBrowser) {
      segment.utterance.addEventListener("end", finishSentence);
      segment.utterance.addEventListener("error", (error) => {
        console.error("TTS playback failed", error);
        if (state.ttsSessionId === sessionId) {
          stopTtsPlayback();
        } else {
          finishSentence();
        }
      });
      state.ttsUtterance = segment.utterance;
      if (!state.ttsSpeaking) {
        state.ttsStartedAt = Date.now();
      }
      state.ttsSpeaking = true;
      maybePauseTalkModeForTts();
      speakSentence(segment.utterance);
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
      cleanupUrl();
      if (state.ttsSessionId === sessionId) {
        finishSentence();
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
    if (!state.ttsSpeaking) {
      state.ttsStartedAt = Date.now();
    }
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
  if (browserSttSupports() && state.captureConfig?.context === "overlay" && browserSttActive) {
    stopBrowserStt();
    const config = state.browserSttConfig;
    config?.onUploadEnd?.();
    if (selectors.voiceTalkBtn) {
      setOverlayTalkState("idle");
    }
  }
  if (state.recording && state.captureConfig?.context === "overlay") {
    stopRecordingSession();
  }
}

let talkVadModulePromise = null;
let talkVadModule = null;
let talkVadHandle = null;
let talkVadFramePtr = null;
let talkVadSamples = [];
let talkVadSampleOffset = 0;
let talkVadSpeechFrames = 0;
let talkVadSilenceFrames = 0;
let talkVadSpeakingUiTimer = null;
let talkVadStarting = false;
let talkVadLastSpeechAt = 0;
let talkTtsCooldownUntil = 0;
let talkTtsResumeTimer = null;
let talkVadAudioContext = null;
let talkVadSource = null;
let talkVadProcessor = null;
let talkVadWorklet = null;
let talkVadGain = null;
let talkLastInterruptAt = 0;
let talkSpeechDetectTimer = null;
// Self-clearing "speech just ended" timer: on the Web Speech path some browsers with
// continuous recognition do not fire onspeechend (and may re-fire speechstart for echo),
// so speech-end is detected deterministically by a short silence after the last result.
let talkSpeechEndTimer = null;
let talkIndicatorRetimer = null;
// Minimum time any lit talk indicator stays on, so brief states don't flash invisibly.
const TALK_INDICATOR_MIN_ON_MS = 500;
// When each indicator last turned on (0 = off). Used to honor the minimum-on duration.
const talkIndicatorOnSince = { user: 0, transcribing: 0 };

function shouldUseTalkVad() {
  if (isBrowserVoiceEnabled()) {
    return false;
  }
  return IS_ANDROID;
}

function supportsTalkVad() {
  const AudioContextCtor = window.AudioContext || window.webkitAudioContext;
  return typeof window !== "undefined" && typeof window.WebRtcVad === "function" && !!AudioContextCtor;
}

function supportsTalkRecognition() {
  return typeof window !== "undefined" && (window.SpeechRecognition || window.webkitSpeechRecognition);
}

function getSpeechRecognitionCtor() {
  return window.SpeechRecognition || window.webkitSpeechRecognition;
}

async function ensureTalkVadModule() {
  if (!supportsTalkVad()) {
    throw new Error("WebRTC VAD is not available in this browser.");
  }
  if (!talkVadModulePromise) {
    talkVadModulePromise = window.WebRtcVad();
  }
  const module = await talkVadModulePromise;
  if (!talkVadHandle) {
    talkVadHandle = module.Create();
    module.Init(talkVadHandle);
    module.set_mode(talkVadHandle, 2);
    talkVadFramePtr = module.malloc(TALK_VAD_FRAME_SIZE * 2);
  }
  talkVadModule = module;
  return module;
}

function resetTalkVadState() {
  talkVadSamples = [];
  talkVadSampleOffset = 0;
  talkVadSpeechFrames = 0;
  talkVadSilenceFrames = 0;
  talkVadLastSpeechAt = 0;
  if (talkVadSpeakingUiTimer) {
    clearTimeout(talkVadSpeakingUiTimer);
    talkVadSpeakingUiTimer = null;
  }
  state.talkVadSpeechActive = false;
}

function downsampleToVadRate(buffer, inputRate) {
  if (inputRate === TALK_VAD_SAMPLE_RATE) {
    return buffer;
  }
  const ratio = inputRate / TALK_VAD_SAMPLE_RATE;
  const newLength = Math.max(1, Math.round(buffer.length / ratio));
  const result = new Float32Array(newLength);
  let offset = 0;
  for (let i = 0; i < newLength; i += 1) {
    const nextOffset = Math.round((i + 1) * ratio);
    let sum = 0;
    let count = 0;
    for (; offset < nextOffset && offset < buffer.length; offset += 1) {
      sum += buffer[offset];
      count += 1;
    }
    result[i] = count ? sum / count : 0;
  }
  return result;
}

function floatToInt16(buffer) {
  const result = new Int16Array(buffer.length);
  for (let i = 0; i < buffer.length; i += 1) {
    const sample = Math.max(-1, Math.min(1, buffer[i]));
    result[i] = sample < 0 ? sample * 0x8000 : sample * 0x7fff;
  }
  return result;
}

/**
 * The "pause before reply" setting (state.talkPauseMs, in seconds) expressed as a number
 * of 20ms VAD frames. Mirrors getTalkFinalizePauseMs() so both recognition paths honor the
 * same configured silence threshold instead of the VAD path being hardcoded to 3s.
 */
function getTalkVadSilenceFramesToStop() {
  const pauseMs = Math.max(0, Math.round((state.talkPauseMs || 3) * 1000));
  return Math.max(1, Math.round(pauseMs / TALK_VAD_FRAME_MS));
}

/**
 * Spin up the AudioWorklet that does the anti-alias low-pass + decimation to 16 kHz +
 * int16 conversion off the main thread, and route its PCM through processTalkVadPcm on
 * the main thread. Returns false (and cleans up) when AudioWorklet is unavailable, in
 * which case the caller may fall back to a main-thread ScriptProcessor.
 */
async function setupTalkVadWorklet(audioContext) {
  try {
    await audioContext.audioWorklet.addModule("/static/js/talk-vad-processor.js");
    talkVadWorklet = new AudioWorkletNode(audioContext, "talk-vad", {
      numberOfInputs: 1,
      numberOfOutputs: 0,
    });
    talkVadWorklet.port.onmessage = (event) => {
      processTalkVadPcm(event.data);
    };
    talkVadSource.connect(talkVadWorklet);
    return true;
  } catch (error) {
    console.warn("AudioWorklet unavailable, falling back to ScriptProcessor", error);
    if (talkVadWorklet) {
      talkVadWorklet.disconnect();
      talkVadWorklet = null;
    }
    return false;
  }
}

/**
 * Main-thread tail of the VAD capture pipeline. `pcm` is a 16 kHz int16 frame (both the
 * AudioWorklet and the ScriptProcessor fallback hand it already downsampled + int16), which
 * is fed frame-by-frame to the WebRTC GMM VAD. This body owns all the VAD decision logic
 * that depends on main-thread state (state, the WASM module, timers, recorder).
 */
function processTalkVadPcm(pcm) {
  if (!state.talkModeEnabled || state.talkPausedForTts) {
    return;
  }
  if (state.ttsSpeaking || Date.now() < talkTtsCooldownUntil) {
    if (state.talkRecorder) {
      state.talkRecorderDiscard = true;
      stopTalkRecorder(false);
    }
    state.talkVadSpeechActive = false;
    state.talkUserSpeaking = false;
    clearTalkSpeechTimers();
    return;
  }
  if (!talkVadModule || !talkVadHandle || !talkVadFramePtr) {
    return;
  }
  for (let i = 0; i < pcm.length; i += 1) {
    talkVadSamples.push(pcm[i]);
  }
  while (talkVadSamples.length - talkVadSampleOffset >= TALK_VAD_FRAME_SIZE) {
    const frame = talkVadSamples.slice(
      talkVadSampleOffset,
      talkVadSampleOffset + TALK_VAD_FRAME_SIZE
    );
    talkVadSampleOffset += TALK_VAD_FRAME_SIZE;
    talkVadModule.HEAP16.set(frame, talkVadFramePtr / 2);
    const result = talkVadModule.Process(
      talkVadHandle,
      TALK_VAD_SAMPLE_RATE,
      talkVadFramePtr,
      TALK_VAD_FRAME_SIZE
    );
    let isSpeech = result > 0;
    // Energy gate: a near-silent frame (RMS below the noise floor) is never "speech"
    // even if the GMM VAD tags it, so the assistant's echoed TTS cannot start a bogus
    // utterance or trigger a barge-in. RMS computed on the int16 frame, threshold scaled
    // from the float TALK_VAD_MIN_FRAME_RMS.
    if (isSpeech) {
      let frameSum = 0;
      for (let s = 0; s < frame.length; s += 1) {
        frameSum += frame[s] * frame[s];
      }
      const rms = Math.sqrt(frameSum / frame.length);
      if (rms < TALK_VAD_MIN_FRAME_RMS * 0x7fff) {
        isSpeech = false;
      }
    }
    if (isSpeech) {
      talkVadLastSpeechAt = Date.now();
      talkVadSpeechFrames += 1;
      talkVadSilenceFrames = 0;
    } else {
      talkVadSilenceFrames += 1;
      talkVadSpeechFrames = Math.max(0, talkVadSpeechFrames - 1);
    }
    if (talkVadSpeechFrames >= TALK_VAD_SPEECH_FRAMES_TO_START) {
      if (!state.talkVadSpeechActive) {
        state.talkVadSpeechActive = true;
        state.talkInterruptionSent = false;
        state.talkSpeechStartAt = Date.now();
        clearTalkSpeechTimers();
        state.talkSpeechTimer = setTimeout(() => {
          if (state.talkVadSpeechActive) {
            handleTalkInterruptionThreshold();
          }
        }, TALK_VAD_SPEAKING_UI_DELAY_MS);
        if (!talkVadSpeakingUiTimer) {
          talkVadSpeakingUiTimer = setTimeout(() => {
            if (state.talkVadSpeechActive) {
              state.talkUserSpeaking = true;
              updateTalkStatusUi();
            }
            talkVadSpeakingUiTimer = null;
          }, TALK_VAD_SPEAKING_UI_DELAY_MS);
        }
      }
      if (!state.talkRecorder) {
        startTalkRecorder();
      }
    } else if (talkVadSilenceFrames >= getTalkVadSilenceFramesToStop()) {
      if (state.talkRecorder) {
        stopTalkRecorder(true);
      }
      if (state.talkVadSpeechActive || state.talkUserSpeaking) {
        state.talkVadSpeechActive = false;
        state.talkUserSpeaking = false;
        clearTalkSpeechTimers();
        if (talkVadSpeakingUiTimer) {
          clearTimeout(talkVadSpeakingUiTimer);
          talkVadSpeakingUiTimer = null;
        }
      }
      talkVadSpeechFrames = 0;
    }
  }
  if (
    state.talkVadSpeechActive &&
    talkVadLastSpeechAt &&
    Date.now() - talkVadLastSpeechAt > TALK_VAD_SILENCE_TIMEOUT_MS
  ) {
    if (state.talkRecorder) {
      stopTalkRecorder(true);
    }
    state.talkVadSpeechActive = false;
    state.talkUserSpeaking = false;
    clearTalkSpeechTimers();
    if (talkVadSpeakingUiTimer) {
      clearTimeout(talkVadSpeakingUiTimer);
      talkVadSpeakingUiTimer = null;
    }
  }
  if (talkVadSampleOffset > 4096) {
    talkVadSamples = talkVadSamples.slice(talkVadSampleOffset);
    talkVadSampleOffset = 0;
  }
  updateTalkStatusUi();
}

async function startTalkRecorder() {
  if (state.talkRecorder) return;
  if (typeof MediaRecorder === "undefined") {
    alert("Talk mode recording is not supported in this browser.");
    logError("Talk mode MediaRecorder unsupported", new Error("MediaRecorder missing"));
    return;
  }
  const stream = await ensureTalkStream();
  const recorder = new MediaRecorder(stream);
  state.talkAudioChunks = [];
  state.talkRecorderShouldTranscribe = false;
  state.talkRecorderDiscard = !!state.ttsSpeaking;
  if (!state.talkSpeechStartAt) {
    state.talkSpeechStartAt = Date.now();
  }
  recorder.ondataavailable = (event) => {
    if (event.data.size > 0) {
      state.talkAudioChunks.push(event.data);
    }
  };
  recorder.onstop = () => {
    const startedAt = state.talkSpeechStartAt;
    const duration = startedAt ? Date.now() - startedAt : 0;
    const shouldTranscribe =
      state.talkRecorderShouldTranscribe &&
      !state.talkRecorderDiscard &&
      duration >= TALK_VAD_MIN_RECORD_MS &&
      !state.ttsSpeaking &&
      Date.now() >= talkTtsCooldownUntil;
    state.talkRecorder = null;
    handleTalkRecordingStop(shouldTranscribe, recorder.mimeType);
  };
  recorder.start();
  state.talkRecorder = recorder;
  updateTalkStatusUi();
}

function stopTalkRecorder(shouldTranscribe = false) {
  const recorder = state.talkRecorder;
  if (!recorder) {
    state.talkRecorderShouldTranscribe = false;
    return;
  }
  state.talkVadSpeechActive = false;
  state.talkRecorderShouldTranscribe = shouldTranscribe;
  try {
    recorder.stop();
  } catch (error) {
    console.warn("Talk recorder stop failed", error);
  }
}

async function startTalkVad() {
  if (!state.talkModeEnabled || state.talkVadActive) return;
  if (talkVadStarting) return;
  talkVadStarting = true;
  if (Date.now() < talkTtsCooldownUntil) {
    talkVadStarting = false;
    talkTtsResumeTimer = setTimeout(startTalkVad, talkTtsCooldownUntil - Date.now());
    return;
  }
  try {
    await ensureTalkVadModule();
  } catch (error) {
    talkVadStarting = false;
    alert("Talk mode VAD is not available in this browser.");
    logError("Talk mode VAD unavailable", error);
    return;
  }
  const stream = await ensureTalkStream();
  const AudioContextCtor = window.AudioContext || window.webkitAudioContext;
  const audioContext = new AudioContextCtor();
  talkVadAudioContext = audioContext;
  talkVadSource = audioContext.createMediaStreamSource(stream);
  state.talkVadActive = true;
  talkVadStarting = false;
  state.talkPausedForTts = false;
  resetTalkVadState();

  // Capture front-end: an AudioWorklet performs the anti-alias low-pass + decimation to
  // 16 kHz + int16 conversion off the main thread and posts PCM chunks to the main thread,
  // which runs the VAD decision logic (needs `state`, the WASM module, timers, recorder).
  const workletOk = await setupTalkVadWorklet(audioContext);
  if (!workletOk) {
    // Fallback for browsers without AudioWorklet: deprecated ScriptProcessor does the same
    // DSP inline on the main thread via the shared processTalkVadPcm pipeline.
    talkVadProcessor = audioContext.createScriptProcessor(4096, 1, 1);
    talkVadGain = audioContext.createGain();
    talkVadGain.gain.value = 0;
    talkVadSource.connect(talkVadProcessor);
    talkVadProcessor.connect(talkVadGain);
    talkVadGain.connect(audioContext.destination);
    talkVadProcessor.onaudioprocess = (event) => {
      const input = event.inputBuffer.getChannelData(0);
      processTalkVadPcm(floatToInt16(downsampleToVadRate(input, event.inputBuffer.sampleRate)));
    };
  }
  audioContext.resume().catch(() => {});
  logEvent(
    workletOk
      ? "Talk mode VAD started (AudioWorklet)"
      : "Talk mode VAD started (ScriptProcessor fallback)"
  );
  updateTalkStatusUi();
}

function stopTalkVad(pausedForTts = false) {
  state.talkPausedForTts = pausedForTts;
  talkVadStarting = false;
  if (talkTtsResumeTimer) {
    clearTimeout(talkTtsResumeTimer);
    talkTtsResumeTimer = null;
  }
  if (talkVadProcessor) {
    talkVadProcessor.disconnect();
    talkVadProcessor.onaudioprocess = null;
  }
  if (talkVadWorklet) {
    talkVadWorklet.disconnect();
    talkVadWorklet.port.onmessage = null;
  }
  if (talkVadSource) {
    talkVadSource.disconnect();
  }
  if (talkVadGain) {
    talkVadGain.disconnect();
  }
  if (talkVadAudioContext) {
    talkVadAudioContext.close().catch(() => {});
  }
  talkVadAudioContext = null;
  talkVadProcessor = null;
  talkVadWorklet = null;
  talkVadSource = null;
  talkVadGain = null;
  resetTalkVadState();
  clearTalkSpeechTimers();
  stopTalkRecorder(false);
  state.talkUserSpeaking = false;
  state.talkVadActive = false;
  updateTalkStatusUi();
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
  const useVad = shouldUseTalkVad();
  if (desired) {
    if (useVad && !supportsTalkVad()) {
      alert("Talk mode VAD is not supported in this browser.");
      state.talkModeEnabled = false;
      updateTalkStatusUi();
      return;
    }
    if (!useVad && !supportsTalkRecognition()) {
      alert("Talk mode is not supported in this browser.");
      state.talkModeEnabled = false;
      updateTalkStatusUi();
      return;
    }
  }
  state.talkModeEnabled = desired;
  logEvent(state.talkModeEnabled ? "Talk mode enabled" : "Talk mode disabled");
  if (!state.talkModeEnabled) {
    if (useVad) {
      stopTalkVad();
    } else {
      stopTalkRecognition();
    }
    stopTalkStream();
  } else {
    if (useVad) {
      startTalkVad();
    } else {
      startTalkRecognition();
    }
  }
  maybePauseTalkModeForTts();
  updateTalkStatusUi();
}

function updateTalkIndicators({ listening, userSpeaking, detecting, vadActive, assistantSpeaking, pausedForTts, transcribing, transcriptUploading, speechPause }) {
  // Honor minimum-on duration: a lit "user"/"transcribing" indicator stays up
  // until it has been lit for at least TALK_INDICATOR_MIN_ON_MS, and we schedule
  // a re-render for the moment it may turn off.
  const maybeHold = (key, on) => {
    if (on) {
      if (!talkIndicatorOnSince[key]) talkIndicatorOnSince[key] = Date.now();
      return true;
    }
    if (talkIndicatorOnSince[key]) {
      const remaining = TALK_INDICATOR_MIN_ON_MS - (Date.now() - talkIndicatorOnSince[key]);
      if (remaining > 0) return true;
      talkIndicatorOnSince[key] = 0;
    }
    return false;
  };
  // The user badge stays lit both while a voice is actually detected (green) and while a
  // finished utterance is paused before being handed to the STT/API (yellow). Keying the
  // lit-gate only on speaking/VAD would drop the badge to gray as soon as speech stops,
  // so the yellow pause would never show.
  const userLit = maybeHold(
    "user",
    !!userSpeaking || !!vadActive || !!speechPause || !!transcriptUploading
  );
  const transcribingLit = maybeHold("transcribing", !!transcribing);
  // Schedule wake-up if a lit indicator is still in its minimum-on window.
  if (talkIndicatorRetimer) { clearTimeout(talkIndicatorRetimer); talkIndicatorRetimer = null; }
  let minRemaining = 0;
  for (const key of ["user", "transcribing"]) {
    if (talkIndicatorOnSince[key]) {
      minRemaining = Math.max(minRemaining, TALK_INDICATOR_MIN_ON_MS - (Date.now() - talkIndicatorOnSince[key]));
    }
  }
  if (minRemaining > 0) {
    talkIndicatorRetimer = setTimeout(updateTalkStatusUi, minRemaining + 20);
  }
  if (selectors.talkStatus) {
    let status = "Idle";
    if (!state.talkModeEnabled) {
      status = "Talk mode off";
    } else if (transcribingLit) {
      status = "Transcribing…";
    } else if (userSpeaking || vadActive) {
      status = "User speaking…";
    } else if (speechPause) {
      status = "Waiting for reply…";
    } else if (detecting) {
      status = "Detecting speech…";
    } else if (pausedForTts) {
      status = "Paused (TTS playback)";
    } else if (listening) {
      status = "Listening";
    } else {
      status = "Restarting listener…";
    }
    selectors.talkStatus.textContent = status;
  }
  if (selectors.talkUserIndicator) {
    // green = a voice is actually detected/speaking now; yellow = speech turn over but the
    // transcript is still being handed to the STT/API (pause before reply, or VAD upload)
    const green = userLit && (userSpeaking || vadActive);
    const yellow = userLit && !green && (transcriptUploading || speechPause);
    selectors.talkUserIndicator.classList.toggle("bg-success", green);
    selectors.talkUserIndicator.classList.toggle("bg-warning", yellow);
    selectors.talkUserIndicator.classList.toggle("text-dark", green || yellow);
    if (!green && !yellow) {
      selectors.talkUserIndicator.classList.remove("text-dark");
    }
    selectors.talkUserIndicator.classList.toggle("bg-secondary", !userLit);
  }
  if (selectors.talkAssistantIndicator) {
    selectors.talkAssistantIndicator.classList.toggle("bg-info", !!assistantSpeaking);
    selectors.talkAssistantIndicator.classList.toggle("bg-secondary", !assistantSpeaking);
    selectors.talkAssistantIndicator.classList.toggle("text-dark", !!assistantSpeaking);
  }
  if (selectors.talkTranscribingIndicator) {
    selectors.talkTranscribingIndicator.classList.toggle("bg-primary", transcribingLit);
    selectors.talkTranscribingIndicator.classList.toggle("text-dark", transcribingLit);
    selectors.talkTranscribingIndicator.classList.toggle("bg-secondary", !transcribingLit);
  }
}

function updateTalkStatusUi() {
  const listening =
    state.talkModeEnabled &&
    !state.talkPausedForTts &&
    (!!state.talkRecognition || state.talkVadActive);
  const userSpeaking = !!state.talkUserSpeaking;
  const assistantSpeaking = isAssistantSpeaking();
  updateTalkIndicators({
    listening,
    userSpeaking,
    detecting: !!state.talkSpeechDetecting,
    vadActive: !!state.talkVadSpeechActive,
    assistantSpeaking,
    pausedForTts: !!state.talkPausedForTts,
    transcribing: !!state.talkTranscribing,
    transcriptUploading: !!state.talkTranscriptUploading,
    speechPause: !!state.talkSpeechPause,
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

// Microphone capture options. echoCancellation/noiseSuppression/autoGainControl reduce
// the assistant's own TTS audio bleeding back into the mic, which otherwise produces
// bogus VAD "speech" and self-triggered barge-ins.
const MIC_AUDIO_CONSTRAINTS = {
  echoCancellation: true,
  noiseSuppression: true,
  autoGainControl: true,
};

async function getUserMediaWithFallback() {
  try {
    return await navigator.mediaDevices.getUserMedia({ audio: MIC_AUDIO_CONSTRAINTS });
  } catch (error) {
    // Some platforms (older Android, niche builds) refuse the advanced constraints even
    // though they support plain capture; retry with defaults rather than failing outright.
    console.warn("Microphone with processing constraints unavailable, retrying with defaults", error);
    return navigator.mediaDevices.getUserMedia({ audio: true });
  }
}

async function ensureTalkStream() {
  if (state.talkStream) {
    return state.talkStream;
  }
  try {
    const stream = await getUserMediaWithFallback();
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
  if (talkFinalizeTimer) {
    clearTimeout(talkFinalizeTimer);
    talkFinalizeTimer = null;
  }
  if (talkSpeechEndTimer) {
    clearTimeout(talkSpeechEndTimer);
    talkSpeechEndTimer = null;
  }
}

// Set the "Transcribing…" (processing) flag and re-render when it changes.
function setTalkTranscribing(on) {
  if (!!state.talkTranscribing === !!on) return;
  state.talkTranscribing = !!on;
  updateTalkStatusUi();
}

// Set the "audio being transferred to the STT API" (yellow) flag and re-render.
function setTalkTranscriptUploading(on) {
  if (!!state.talkTranscriptUploading === !!on) return;
  state.talkTranscriptUploading = !!on;
  updateTalkStatusUi();
}

// How long after the last Web Speech event before we consider speech ended (green -> yellow).
const TALK_SPEECH_END_GRACE_MS = 500;

// Called on every speech-activity event (speechstart, onspeechend, onresult): keep the
// "voice detected" (green) badge lit and (re)arm the end-timer that flips it to yellow.
function markTalkSpeechActive() {
  state.talkUserSpeaking = true;
  state.talkSpeechPause = false;
  if (talkSpeechEndTimer) {
    clearTimeout(talkSpeechEndTimer);
    talkSpeechEndTimer = null;
  }
  talkSpeechEndTimer = setTimeout(onTalkSpeechEndGrace, TALK_SPEECH_END_GRACE_MS);
}

// Speech has gone silent for TALK_SPEECH_END_GRACE_MS: clear green. If a final transcript is
// pending it turns yellow (pause before reply); otherwise the badge goes gray.
function onTalkSpeechEndGrace() {
  talkSpeechEndTimer = null;
  state.talkUserSpeaking = false;
  state.talkSpeechDetecting = false;
  // Only enter the yellow pause if there is an utterance waiting to be handed to the API.
  state.talkSpeechPause = !!talkPendingFinal;
  updateTalkStatusUi();
}

// Minimum pause before a Talk Mode utterance is considered finished and the assistant
// is triggered. Shorter pauses (e.g. thinking mid-sentence) are ignored. Configurable
// globally via the "Talk mode pause before reply" setting (state.talkPauseMs, seconds).
const TALK_DEDUPE_WINDOW_MS = 4000;
let talkPendingFinal = "";
let talkFinalizeTimer = null;
let talkDedupe = [];

function pruneTalkDedupe() {
  const now = Date.now();
  talkDedupe = talkDedupe.filter((item) => now - item.time < TALK_DEDUPE_WINDOW_MS);
}

function rememberTalkTranscript(text) {
  pruneTalkDedupe();
  talkDedupe.push({ text, time: Date.now() });
}

function seenTalkTranscript(text) {
  pruneTalkDedupe();
  return talkDedupe.some((item) => item.text === text);
}

function handleTalkRecordingStop(shouldTranscribe, mimeType) {
  state.talkRecorderShouldTranscribe = false;
  state.talkVadSpeechActive = false;
  if (state.talkRecorderDiscard || state.ttsSpeaking || Date.now() < talkTtsCooldownUntil) {
    state.talkRecorderDiscard = false;
    state.talkAudioChunks = [];
    state.talkSpeechStartAt = null;
    logEvent("Talk mode recording discarded during TTS", "warn");
    return;
  }
  state.talkRecorderDiscard = false;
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
      // Processing phase: show "Transcribing…" until the reply arrives.
      setTalkTranscribing(true);
      // Audio being sent to the STT API (yellow).
      setTalkTranscriptUploading(true);
    },
    onTranscript: async (text) => {
      const transcript = (text || "").trim();
      if (!transcript) {
        logEvent("Talk mode transcript was empty", "warn");
        return;
      }
      // Audio has reached the STT API; STT transfer is done (yellow off). The
      // "Transcribing…" phase continues until the chat reply arrives.
      setTalkTranscriptUploading(false);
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
    onUploadEnd: () => {
      // Upload + chat round-trip finished: processing phase is over.
      setTalkTranscribing(false);
      setTalkTranscriptUploading(false);
    },
  });
}

async function startTalkRecognition() {
  if (!state.talkModeEnabled) return;
  if (!supportsTalkRecognition()) {
    alert("Talk mode is not supported in this browser (SpeechRecognition missing).");
    logError("Talk mode unsupported", new Error("SpeechRecognition missing"));
    return;
  }
  if (state.talkRecognition) {
    return;
  }
  const Ctor = getSpeechRecognitionCtor();
  const recognition = new Ctor();
  // Keep listening continuously so short pauses mid-speech don't finalize the utterance;
  // dispatch only after the configured "pause before reply" of silence.
  recognition.continuous = true;
  recognition.interimResults = true;
  recognition.lang = getVoiceLang();
  recognition.onstart = () => {
    state.talkPausedForTts = false;
    logEvent("Talk mode listener started");
    updateTalkStatusUi();
  };
  recognition.onend = () => {
    state.talkRecognition = null;
    if (talkSpeechDetectTimer) {
      clearTimeout(talkSpeechDetectTimer);
      talkSpeechDetectTimer = null;
    }
    clearTalkSpeechTimers();
    state.talkUserSpeaking = false;
    state.talkSpeechDetecting = false;
    // Speech turn is over. If a transcript is pending, enter the yellow "pause before
    // reply" window and let the configured silence delay elapse before dispatching the
    // API request (which turns the "Transcribing…" badge blue). Do NOT dispatch here,
    // otherwise the yellow pause is skipped entirely (green -> blue in one step).
    const finalText = (talkPendingFinal || "").trim();
    state.talkSpeechPause = !!finalText;
    if (finalText) {
      resetTalkFinalizeTimer();
    }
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
    state.talkSpeechPause = false;
    updateTalkStatusUi();
  };
  recognition.onspeechstart = () => {
    // New speech: green on, yellow off, and (re)arm the self-clearing speech-end timer so
    // the badge deterministically turns yellow shortly after we stop talking.
    markTalkSpeechActive();
    state.talkSpeechDetecting = true;
    state.talkInterruptionSent = false;
    state.talkSpeechStartAt = Date.now();
    // New speech starts a fresh processing window (drop any lingering Transcribing badge).
    setTalkTranscribing(false);
    setTalkTranscriptUploading(false);
    logEvent("Talk mode: speech detected");
    clearTalkSpeechTimers();
    state.talkSpeechTimer = setTimeout(() => {
      if (state.talkUserSpeaking) {
        handleTalkInterruptionThreshold();
      }
    }, 2000);
    if (talkSpeechDetectTimer) {
      clearTimeout(talkSpeechDetectTimer);
      talkSpeechDetectTimer = null;
    }
    // Keep the brief "detecting" phase visible long enough to not flash.
    talkSpeechDetectTimer = setTimeout(() => {
      talkSpeechDetectTimer = null;
      state.talkSpeechDetecting = false;
      updateTalkStatusUi();
    }, TALK_INDICATOR_MIN_ON_MS);
    // New speech has started — keep the utterance open; restart the finalize countdown.
    resetTalkFinalizeTimer();
    updateTalkStatusUi();
  };
  recognition.onspeechend = () => {
    // Strong speech-end signal: treat as the start of the silence pause, but guard against
    // an immediate re-detection (echo) by letting the grace timer decide the badge color.
    markTalkSpeechActive();
    if (talkSpeechDetectTimer) {
      clearTimeout(talkSpeechDetectTimer);
      talkSpeechDetectTimer = null;
    }
    clearTalkSpeechTimers();
    resetTalkFinalizeTimer();
    updateTalkStatusUi();
  };
  recognition.onresult = (event) => {
    let finalText = "";
    for (let i = event.resultIndex; i < event.results.length; i += 1) {
      const res = event.results[i];
      const text = res?.[0]?.transcript ? String(res[0].transcript).trim() : "";
      if (!text) continue;
      if (res?.isFinal) {
        finalText += `${text} `;
      }
    }
    finalText = finalText.trim();
    // Any result means speech activity (keeps green on and arms the end-timer).
    markTalkSpeechActive();
    if (finalText) {
      // resultIndex points to new results, not the entire utterance. Keep earlier
      // finalized fragments, including across automatic recognition restarts.
      talkPendingFinal = [talkPendingFinal, finalText].filter(Boolean).join(" ");
    }
    // Interim results also indicate ongoing speech: postpone sending pending text.
    if (talkPendingFinal) {
      resetTalkFinalizeTimer();
    }
    updateTalkStatusUi();
  };
  state.talkRecognition = recognition;
  try {
    recognition.start();
  } catch (error) {
    logError("Talk mode failed to start", error);
  }
  updateTalkStatusUi();
}

// (Re)start the silence countdown; when it elapses with no further speech the pending
// Talk Mode transcript is dispatched.
function resetTalkFinalizeTimer() {
  if (talkFinalizeTimer) {
    clearTimeout(talkFinalizeTimer);
    talkFinalizeTimer = null;
  }
  talkFinalizeTimer = setTimeout(() => {
    talkFinalizeTimer = null;
    const finalText = (talkPendingFinal || "").trim();
    talkPendingFinal = "";
    if (finalText && !seenTalkTranscript(finalText)) {
      dispatchTalkPendingFinalWith(finalText);
    }
  }, getTalkFinalizePauseMs());
}

// The configured "pause before reply" in milliseconds (state.talkPauseMs is in seconds).
function getTalkFinalizePauseMs() {
  return Math.max(0, Math.round((state.talkPauseMs || 3) * 1000));
}

function dispatchTalkPendingFinalWith(transcript) {
  if (!transcript || !state.talkModeEnabled) {
    return;
  }
  // Dispatch ends the yellow pause; "Transcribing…" (blue) takes over until the reply.
  state.talkSpeechPause = false;
  if (seenTalkTranscript(transcript)) {
    const snippet = getLogSnippet(transcript, 120);
    logEvent(snippet ? `Talk mode duplicate ignored: \"${snippet}\"` : "Talk mode duplicate ignored", "warn");
    return;
  }
  rememberTalkTranscript(transcript);
  const snippet = getLogSnippet(transcript, 120);
  logEvent(snippet ? `Talk mode transcript: \"${snippet}\"` : "Talk mode transcript received");
  if (state.loading) {
    logEvent("Talk mode transcript ready but waiting for current reply to finish", "warn");
    if (selectors.messageInput) {
      selectors.messageInput.value = transcript;
    }
    // The current chat call owns the processing phase; nothing of ours to clear yet.
    setTalkTranscribing(false);
    return;
  }
  if (!voiceSendHandler) {
    logError("Voice send handler not configured", new Error("missing handler"));
    setTalkTranscribing(false);
    return;
  }
  // Processing phase: show "Transcribing…" from now until the assistant's reply arrives.
  setTalkTranscribing(true);
  voiceSendHandler(transcript).catch((error) => logError("Talk mode failed to send transcript", error)).finally(() => {
    // Reply rendered — the processing phase is over.
    setTalkTranscribing(false);
  });
}

function stopTalkRecognition(pausedForTts = false) {
  state.talkPausedForTts = pausedForTts;
  if (talkSpeechDetectTimer) {
    clearTimeout(talkSpeechDetectTimer);
    talkSpeechDetectTimer = null;
  }
  clearTalkSpeechTimers();
  state.talkUserSpeaking = false;
  state.talkSpeechDetecting = false;
  state.talkVadSpeechActive = false;
  state.talkTranscriptUploading = false;
  state.talkSpeechPause = false;
  if (!pausedForTts) {
    state.talkTranscribing = false;
  }
  talkPendingFinal = "";
  if (talkFinalizeTimer) {
    clearTimeout(talkFinalizeTimer);
    talkFinalizeTimer = null;
  }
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
  // Cooldown gate: refuse to barge in repeatedly from a single (possibly echoed) burst of
  // audio, which would otherwise cause rapid stop/restart churn of TTS.
  if (Date.now() < talkLastInterruptAt + TALK_TTS_COOLDOWN_MS) {
    return;
  }
  // Echo gate: only interrupt if user speech actually began while / after the assistant was
  // already speaking. If the speech was detected before TTS started, it cannot be a
  // barge-in against this playback, so skip it.
  if (state.talkSpeechStartAt && state.ttsStartedAt) {
    if (state.talkSpeechStartAt < state.ttsStartedAt - 200) {
      return;
    }
  }
  state.talkInterruptionSent = true;
  talkLastInterruptAt = Date.now();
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
  return !!(state.ttsSpeaking && (state.ttsAudio || state.ttsUtterance));
}

function maybePauseTalkModeForTts() {
  const shouldPause =
    state.talkModeEnabled &&
    (state.speakerModeEnabled || shouldUseTalkVad()) &&
    (isAssistantSpeaking() || state.ttsSpeaking);
  if (shouldPause) {
    if (shouldUseTalkVad()) {
      talkTtsCooldownUntil = Date.now() + TALK_TTS_COOLDOWN_MS;
      stopTalkVad(true);
    } else {
      stopTalkRecognition(true);
    }
  } else if (state.talkModeEnabled && !state.talkPausedForTts) {
    if (shouldUseTalkVad()) {
      if (!state.talkVadActive) {
        startTalkVad();
      }
    } else if (!state.talkRecognition) {
      startTalkRecognition();
    }
  }
  updateTalkStatusUi();
}

function resumeTalkModeAfterTts() {
  if (state.talkModeEnabled && state.talkPausedForTts) {
    state.talkPausedForTts = false;
    if (shouldUseTalkVad()) {
      if (Date.now() < talkTtsCooldownUntil) {
        if (talkTtsResumeTimer) {
          clearTimeout(talkTtsResumeTimer);
        }
        talkTtsResumeTimer = setTimeout(startTalkVad, talkTtsCooldownUntil - Date.now());
      } else {
        startTalkVad();
      }
    } else {
      startTalkRecognition();
    }
  }
  updateTalkStatusUi();
}

// --- LLM-based dictation punctuation & capitalization finish pass --------

const DICTATION_LLM_PROMPT =
  "Fix capitalization, sentence beginnings, and punctuation of the following dictation transcript. " +
  "Keep the words exactly as spoken — do not add, remove, or change words. " +
  "German and English are supported; match the language of the input. " +
  "Return only the corrected text, no explanation.";

async function runLlmFinishPunctuation(text) {
  if (!text || !text.trim()) {
    return text;
  }
  const snippet = getLogSnippet(text, 120);
  logEvent(`Dictation LLM input: "${snippet}"`);
  try {
    const response = await apiRequest("/advisor", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        messages: [{ role: "user", content: text }],
        system_prompt: DICTATION_LLM_PROMPT,
      }),
    });
    const finished = (response?.reply || text).trim();
    if (finished !== text) {
      logEvent(`Dictation LLM changed: "${getLogSnippet(finished, 120)}"`);
    } else {
      logEvent("Dictation LLM returned unchanged");
    }
    return finished;
  } catch (error) {
    logError("LLM punctuation finish failed", error);
    logEvent("Dictation LLM failed — returning original text", "warn");
    return text; // return original on failure
  }
}

// --- Browser speech-to-text (Web Speech API) -----------------------------
// Used in place of the MediaRecorder + /api/transcribe flow when the "browser"
// voice engine is selected. Mirrors the reliable behaviour from voicetest.html.
let browserSttRecognition = null;
let browserSttActive = false;
let browserSttOnFinal = null;
let browserSttOnInterim = null;
let browserSttOnSessionEnd = null;
let browserSttKeepAlive = false;
let browserSttStarting = false;
let browserSttUserStopped = false;
// Set while a push-to-talk button is held down ("inline" or "overlay"), so the browser
// recognition can tell an unexpected onend (auto-restart) from a release (teardown).
let activePushToTalkContext = null;
let browserSttPendingFinal = "";
let browserSttPendingTimer = null;
const BROWSER_STT_SETTLE_MS = 450;

function browserSttSupports() {
  return isBrowserVoiceEnabled() && browserSupportsStt();
}

function browserSttTeardown() {
  clearBrowserSttErrorFallback();
  browserSttRecognition = null;
  browserSttActive = false;
  browserSttOnFinal = null;
  browserSttOnInterim = null;
  browserSttOnSessionEnd = null;
  browserSttKeepAlive = false;
  browserSttStarting = false;
  browserSttUserStopped = false;
  activePushToTalkContext = null;
  state.browserSttConfig = null;
  if (browserSttPendingTimer) {
    clearTimeout(browserSttPendingTimer);
    browserSttPendingTimer = null;
  }
  browserSttPendingFinal = "";
}

// Whether an unexpected end should be followed by an automatic restart instead of a
// teardown. This lets push-to-talk survive the browser ending the recognition session
// on its own (e.g. after a pause, or a one-shot result) without the user releasing the
// button, while still tearing down cleanly once stopBrowserStt() is called.
function browserSttShouldRestartOnEnd() {
  if (!browserSttOnFinal || browserSttUserStopped) {
    return false;
  }
  // Dictation always restarts to keep listening (the browser may end between
  // utterances, and Android repeats results on restart).
  if (browserSttKeepAlive) {
    return true;
  }
  // Push-to-talk: only restart while the pointer is still held down (the caller keeps
  // the recognition alive by not calling stopBrowserStt).
  return activePushToTalkContext !== null;
}

// Flush any pending final transcript and tear the STT state down, exactly like the
// non-keep-alive branch of onend. Guarded so it can safely fire from both onend and
// onerror (a fatal error may also trigger onend afterwards) without running twice.
async function browserSttFinishAndTeardown() {
  clearBrowserSttErrorFallback();
  if (browserSttPendingTimer) {
    clearTimeout(browserSttPendingTimer);
    browserSttPendingTimer = null;
  }
  const finalText = (browserSttPendingFinal || "").trim();
  browserSttPendingFinal = "";
  const finalCallback = browserSttOnFinal;
  const sessionEndCallback = browserSttOnSessionEnd;
  browserSttTeardown();
  // Dispatch the final transcript first and await it (dictation commits the last words),
  // then run the session-end hook (dictation freezes any leftover provisional and runs
  // the optional LLM punctuation pass) to completion. Awaiting both, final before
  // session-end, stops the LLM's later render from being clobbered by a freeze and lets
  // the LLM pass see every final word instead of only the pre-freeze committed text.
  if (finalText && finalCallback) {
    try {
      await finalCallback(finalText);
    } catch (error) {
      logError("Browser STT dispatch failed", error);
    }
  }
  if (sessionEndCallback) {
    try {
      await sessionEndCallback();
    } catch (error) {
      logError("Browser STT session-end callback failed", error);
    }
  }
}

// Fallback recovery for errors that are not followed by an onend. If the recognition
// has not finished (onend clears this timer) within a short window after an error, the
// state is stuck and is released to idle so the buttons do not stay unresponsive until
// a page reload. Long enough to let a normal onend land, short enough that recovery
// feels immediate.
let browserSttErrorFallbackTimer = null;
const BROWSER_STT_ERROR_FALLBACK_MS = 2000;

function scheduleBrowserSttErrorFallback() {
  if (browserSttErrorFallbackTimer) {
    clearTimeout(browserSttErrorFallbackTimer);
  }
  browserSttErrorFallbackTimer = setTimeout(() => {
    browserSttErrorFallbackTimer = null;
    if (browserSttRecognition) {
      // The browser never ended the session after the error — force a clean release so
      // the state (and the button) is not stuck until a page reload.
      const config = state.browserSttConfig;
      browserSttKeepAlive = false;
      browserSttFinishAndTeardown().catch(() => {});
      config?.onRecordingStop?.();
      config?.onUploadEnd?.();
    }
  }, BROWSER_STT_ERROR_FALLBACK_MS);
}

function clearBrowserSttErrorFallback() {
  if (browserSttErrorFallbackTimer) {
    clearTimeout(browserSttErrorFallbackTimer);
    browserSttErrorFallbackTimer = null;
  }
}

async function startBrowserStt({ onFinal, onInterim, onSessionEnd, keepAlive = false }) {
  if (!browserSttSupports()) {
    alert("Browser speech-to-text is not supported in this browser.");
    logError("Browser STT unsupported", new Error("SpeechRecognition missing"));
    return false;
  }
  if (browserSttActive && browserSttRecognition) {
    return true;
  }
  if (browserSttStarting) {
    return false;
  }
  // Always stop any previous recognition before creating a new instance.
  // The browser may have ended the session but left the old object alive
  // (onend hasn't fired yet), which would otherwise lead to two concurrent
  // recognitions.
  if (browserSttRecognition) {
    try {
      browserSttRecognition.stop();
    } catch (_) {
      // ignore
    }
  }
  browserSttTeardown();
  browserSttStarting = true;
  browserSttUserStopped = false;
  const Ctor = getSpeechRecognitionCtor();
  const recognition = new Ctor();
  // Always use continuous=true so the browser does not auto-end the session
  // after a single utterance / short silence.  Results are collected via
  // onresult and dispatched only when stopBrowserStt() is called.
  recognition.continuous = true;
  // Interim results are only requested when a live-interim consumer (dictation)
  // provided an onInterim callback, so other consumers get clean final-only text.
  browserSttOnInterim = typeof onInterim === "function" ? onInterim : null;
  recognition.interimResults = browserSttOnInterim !== null;
  recognition.lang = getVoiceLang();
  browserSttOnFinal = typeof onFinal === "function" ? onFinal : null;
  browserSttOnSessionEnd = typeof onSessionEnd === "function" ? onSessionEnd : null;
  browserSttKeepAlive = keepAlive;

  recognition.onstart = () => {
    logEvent("Browser speech recognition session started");
    browserSttActive = true;
    browserSttStarting = false;
  };
  recognition.onend = () => {
    clearBrowserSttErrorFallback();
    browserSttActive = false;
    browserSttRecognition = null;
    if (browserSttShouldRestartOnEnd()) {
      // Keep listening. This covers dictation (browser may end between utterances and
      // Android repeats results on restart) and push-to-talk while the button is still
      // held — so an unexpected end no longer drops the session on its own.
      logEvent("Browser speech recognition ended; restarting");
      setTimeout(() => {
        if (browserSttShouldRestartOnEnd() && !browserSttRecognition) {
          startBrowserStt({
            onFinal: browserSttOnFinal,
            onInterim: browserSttOnInterim,
            onSessionEnd: browserSttOnSessionEnd,
            keepAlive: browserSttKeepAlive,
          });
        }
      }, 300);
    } else {
      // Recognition finished (e.g. push-to-talk release, or the browser ended the
      // session on its own). Flush any pending final result so the last spoken
      // utterance is not lost, then tear down cleanly.
      logEvent("Browser speech recognition ended");
      browserSttKeepAlive = false;
      browserSttFinishAndTeardown().catch(() => {});
    }
  };
  recognition.onerror = (event) => {
    logError("Browser STT error", event?.error || event);
    // Some errors (not-allowed, network, ...) may not be followed by an onend, which
    // would leave browserSttActive stuck true and make the speech/push-to-talk buttons
    // unresponsive until a page reload. Schedule a fallback: if the browser has not
    // delivered an onend shortly afterwards (which tears down or restarts cleanly and
    // cancels this timer), release the stuck state ourselves.
    scheduleBrowserSttErrorFallback();
  };
  recognition.onresult = (event) => {
    let finalText = "";
    // The full transcript is spread across the slots (slot0 keeps the first words, a new
    // slot opens for each further segment): `combineInterimSlots` concatenates ALL
    // non-final slots so the running text is the real cumulative transcript instead of
    // just the last slot, which would drop earlier words until the utterance goes final.
    const interimText = combineInterimSlots(
      Array.from(event.results),
      event.resultIndex
    );
    for (let i = event.resultIndex; i < event.results.length; i += 1) {
      const res = event.results[i];
      if (res?.isFinal && res[0]?.transcript) {
        finalText += `${res[0].transcript.trim()} `;
      }
    }
    // Diagnostic: dump what the browser actually handed us so dictation's interim handling
    // can be checked against real delivery. The resultIndex + cumulative transcripts show
    // both intra-utterance corrections and the restart-replay of already-final slots.
    {
      const slots = [];
      for (let i = event.resultIndex; i < event.results.length; i += 1) {
        const res = event.results[i];
        slots.push(`${i}${res?.isFinal ? "F" : "i"}:${JSON.stringify(res?.[0]?.transcript || "")}`);
      }
      logEvent(`STT onresult idx=${event.resultIndex} n=${event.results.length} ${slots.join(" | ")}`);
    }
    // Push the live interim transcript to the consumer (dictation) as it is spoken,
    // so text appears while the user is still talking. Interim text is provisional
    // and will be replaced as the browser refines it.
    if (browserSttOnInterim && interimText) {
      // The callback may be async (dictation) or sync (push-to-talk): only attach a
      // rejection handler when it actually returned a Promise.
      const interimResult = browserSttOnInterim(interimText);
      if (interimResult && typeof interimResult.catch === "function") {
        interimResult.catch((error) => logError("Browser STT interim dispatch failed", error));
      }
    }
    const trimmed = finalText.trim();
    if (!trimmed) {
      return;
    }
    browserSttPendingFinal = trimmed;
    if (browserSttPendingTimer) {
      clearTimeout(browserSttPendingTimer);
    }
    browserSttPendingTimer = setTimeout(async () => {
      browserSttPendingTimer = null;
      const text = (browserSttPendingFinal || "").trim();
      browserSttPendingFinal = "";
      if (!text || !browserSttOnFinal) {
        return;
      }
      try {
        await browserSttOnFinal(text);
      } catch (error) {
        logError("Browser STT dispatch failed", error);
      }
    }, BROWSER_STT_SETTLE_MS);
  };

  browserSttRecognition = recognition;
  try {
    recognition.start();
  } catch (error) {
    logError("Browser STT failed to start", error);
    browserSttTeardown();
    return false;
  }
  browserSttStarting = false;
  if (!browserSttRecognition) {
    return false;
  }
  return true;
}

function stopBrowserStt() {
  browserSttKeepAlive = false;
  browserSttUserStopped = true;
  activePushToTalkContext = null;
  logEvent("Browser speech recognition stopped");
  // Flush any pending final transcript immediately instead of discarding it, so a
  // push-to-talk release doesn't lose the last spoken result.
  if (browserSttPendingTimer) {
    clearTimeout(browserSttPendingTimer);
    browserSttPendingTimer = null;
    const text = (browserSttPendingFinal || "").trim();
    browserSttPendingFinal = "";
    const finalCallback = browserSttOnFinal;
    if (text && finalCallback) {
      finalCallback(text).catch((error) => logError("Browser STT dispatch failed", error));
    }
  }
  if (browserSttRecognition) {
    try {
      browserSttRecognition.stop();
    } catch (_) {
      // ignore
    }
  } else {
    browserSttTeardown();
  }
}

// Given a raw (cumulative) transcript from the recognizer, return the portion that has
// not yet been committed. The browser's onresult is cumulative and, notably after the
// session restarts between utterances (dictation runs keepAlive), it re-delivers text we
// have already accepted. `acceptedTranscript` holds the raw transcript we have folded in,
// so we strip that exact prefix to keep rendering both interim and final monotonic
// instead of duplicating the already-committed text.
function newTranscriptPortion(text, acceptedTranscript) {
  let tail = text;
  if (acceptedTranscript && text.startsWith(acceptedTranscript)) {
    tail = text.slice(acceptedTranscript.length).trim();
  }
  return tail;
}

// Surround a dictated region with single spaces where the surrounding text does not
// already provide one, so dictated words never glue onto existing text. The region
// itself may already begin/end with whitespace (e.g. a trigger-word expansion), in
// which case no extra space is added.
function withRegionSpacing(before, region, after) {
  let out = region;
  if (before && !/\s$/.test(before) && !/^\s/.test(out)) {
    out = ` ${out}`;
  }
  if (after && !/^\s/.test(after) && !/\s$/.test(out)) {
    out = `${out} `;
  }
  return out;
}

// Dictation driven by the browser SpeechRecognition API.
async function startBrowserDictation(config) {
  const inputEl = config.targetInput || selectors.messageInput;
  config.onRecordingStart?.();
  logEvent("Browser dictation started");
  // The browser's SpeechRecognition delivers (mostly) cumulative results: each onresult
  // re-sends the transcript recognised so far, and it also refines the words it already
  // sent ("Grund" -> "grundlegende" -> "grundlegende Tätigkeit"). So we can't blindly
  // append every transcript or we would stack the refinements into "Grund grundlegen
  // grundlegende".
  //
  // Instead we render dictation as a single live region whose words REPLACE each other
  // until the recognizer settles on them, and the region follows the current caret:
  //
  //   field = beforeText + committed + provisional + afterText
  //
  //   - beforeText/afterText  everything outside the dictation region (user text, or
  //                           text frozen by moving the caret elsewhere)
  //   - committed             dictation words the recognizer already finalised
  //   - provisional           the words currently being spoken; replaced on every
  //                           interim until they go final
  //
  // The caret marks where beforeText ends and the region grows there. If the user clicks
  // elsewhere mid-dictation we freeze the current provisional into committed and start a
  // fresh region at the new caret, so dictated text can be sprinkled anywhere in the
  // field without restarting recognition.
  const value = inputEl?.value || "";
  const initialCaret =
    typeof inputEl?.selectionStart === "number"
      ? Math.min(inputEl.selectionStart, value.length)
      : value.length;
  let beforeText = value.slice(0, initialCaret);
  let committed = "";
  let provisional = "";
  let afterText = value.slice(initialCaret);

  const setCaret = (pos) => {
    if (typeof inputEl?.setSelectionRange === "function") {
      try {
        inputEl.setSelectionRange(pos, pos);
      } catch (_) {
        // ignore
      }
    }
    // Keep the existing scroll position unless the caret (where the dictation grows)
    // has moved outside the visible area. Only then scroll just enough to bring the
    // caret line back into view. This stops the viewport from jumping to the dictated
    // text on every interim when the user is dictating elsewhere (e.g. at the top of a
    // long canvas), while still following the insertion point when it grows past the
    // visible bottom of the field.
    if (inputEl) {
      try {
        const lineHeight = parseFloat(window.getComputedStyle(inputEl).lineHeight) || 20;
        const caretTop = pos * lineHeight;
        const caretBottom = caretTop + lineHeight;
        const viewTop = inputEl.scrollTop;
        const viewBottom = viewTop + inputEl.clientHeight;
        if (caretBottom > viewBottom) {
          // Caret dropped below the fold: scroll it to just above the bottom edge.
          inputEl.scrollTop = Math.max(viewTop, caretBottom - inputEl.clientHeight);
        } else if (caretTop < viewTop) {
          // Caret moved above the visible area: scroll it into view at the top.
          inputEl.scrollTop = Math.max(0, caretTop);
        }
      } catch (_) {
        // ignore scroll errors
      }
    }
  };

  // Rebuild the field from the four regions and move the caret to the end of the
  // dictation region. `committed` + `provisional` are kept RAW (unexpanded recognizer
  // transcript) so a keepAlive restart replay can be dropped by exact prefix match;
  // spoken punctuation trigger words are expanded here, at render time, for display.
  const render = () => {
    if (!inputEl) {
      return;
    }
    const region = expandPunctuationWords(committed + provisional);
    const spaced = withRegionSpacing(beforeText, region, afterText);
    inputEl.value = `${beforeText}${spaced}${afterText}`;
    setCaret(beforeText.length + spaced.length);
    try {
      inputEl.focus();
    } catch (_) {
      // ignore focus errors
    }
  };

  // Fold the latest recognizer transcript into the live (provisional) region. `raw` is
  // the recognizer's cumulative text for the current period; we first drop anything that
  // already lives in `committed` (a restart re-delivers it), then adopt the rest as the
  // provisional region (refinements replace, never stack).
  //
  // `committed`/`provisional` stay RAW (unexpanded). Expansion runs only in render(), so
  // the prefix strip here compares raw recognizer text to raw committed text and stays
  // exact even when a trigger word is committed half-way: if the recognizer committed
  // "Hallo full" and a restart re-delivers "Hallo full stop Welt", the raw prefix still
  // matches and only "stop Welt" becomes provisional. Expanding inside this step (as it
  // used to) changed the length and broke the prefix match, duplicating the whole line.
  const applyInterim = (raw) => {
    const fullRaw = (raw || "").trim();
    if (!fullRaw) {
      return;
    }
    let delta = fullRaw;
    if (committed && fullRaw.toLowerCase().startsWith(committed.toLowerCase())) {
      delta = fullRaw.slice(committed.length).trim();
    }
    if (!delta) {
      return;
    }
    // Keep `committed` well-formed: after a restart the recognizer re-delivers the
    // committed text without a trailing space, so the next utterance gets a separator.
    // Adding it to `committed` (rather than `delta`) keeps `provisional` trimmed, which
    // the render relies on.
    if (committed && !/\s$/.test(committed) && !/^\s/.test(delta)) {
      committed += " ";
    }
    provisional = delta;
    logEvent(
      `Dictate interim raw="${getLogSnippet(fullRaw, 160)}" delta="${getLogSnippet(delta, 160)}" commited="@${committed}" prov="${getLogSnippet(provisional, 160)}"`
    );
    render();
  };

  // Freeze the current provisional region: it becomes committed (never again replaced).
  const freezeRegion = () => {
    if (!provisional) {
      return;
    }
    // Keep a single separating space between committed chunks.
    if (committed && !/\s$/.test(committed) && !/^\s/.test(provisional)) {
      committed += " ";
    }
    committed += provisional;
    provisional = "";
  };

  // Follow the insertion point. The browser fires `selectionchange` for both real clicks
  // and our own setSelectionRange caret moves; because our moves always land back inside
  // the dictation region, the in-region check below lets them pass through and only
  // relocates on a genuine user navigation.
  const onSelectionChange = () => {
    if (!inputEl || !inputEl.matches(":focus")) {
      return;
    }
    const caret =
      typeof inputEl.selectionStart === "number"
        ? Math.min(inputEl.selectionStart, inputEl.value.length)
        : inputEl.value.length;
    const regionStart = beforeText.length;
    // The dictation region is displayed expanded AND padded with the surrounding-space
    // helper, so its on-screen span is the padded, expanded region -- not the raw
    // committed+provisional lengths. Mirror render() exactly so a caret placed after
    // that padding is still treated as inside the region and not mistaken for a user
    // click (which would freeze every provisional word into committed and duplicate it).
    const regionEnd =
      beforeText.length +
      withRegionSpacing(
        beforeText,
        expandPunctuationWords(committed + provisional),
        afterText
      ).length;
    // Still inside the region (or at its end): the user is just reviewing/editing the
    // dictation, keep growing there.
    if (caret >= regionStart && caret <= regionEnd) {
      return;
    }
    // The user moved elsewhere: freeze the current region and relocate to the caret.
    freezeRegion();
    const current = inputEl.value || "";
    beforeText = current.slice(0, caret);
    afterText = current.slice(caret);
  };

  document.addEventListener("selectionchange", onSelectionChange);
  inputEl?.addEventListener("pointerdown", onSelectionChange);

  const started = await startBrowserStt({
    onSessionEnd: async () => {
      document.removeEventListener("selectionchange", onSelectionChange);
      inputEl?.removeEventListener("pointerdown", onSelectionChange);
      // Freeze anything still provisional so the LLM pass sees the complete dictation
      // (this is a no-op when onFinal already committed it before this callback ran).
      freezeRegion();
      if (state.llmFinishPunctuation && committed) {
        logEvent("Dictation: starting LLM punctuation pass");
        // Feed the expanded text (real punctuation, not trigger words) to the LLM and
        // keep its corrected output as the final display text. This runs after onFinal,
        // so committed no longer needs to match a recognizer replay.
        const finished = await runLlmFinishPunctuation(expandPunctuationWords(committed));
        committed = finished;
        render();
        logEvent("Dictation: LLM punctuation pass complete");
      }
    },
    onInterim: async (interim) => {
      applyInterim(interim);
    },
    onFinal: async (transcript) => {
      const text = (transcript || "").trim();
      if (!text) {
        return;
      }
      applyInterim(text);
      freezeRegion();
      logEvent(
        `Dictate final: commit="${getLogSnippet(committed, 120)}" before="@${beforeText}" after="${
          afterText ? afterText.slice(0, 40) : ""
        }"`
      );
    },
    keepAlive: true,
  });
  if (!started) {
    config.onRecordingStop?.();
    config.onError?.();
    config.onUploadEnd?.();
    resetSpeechButton(config.statusButton, config.buttonLabel || "🎤 Speech");
  }
  return started;
}

function stopBrowserDictation(config) {
  stopBrowserStt();
  config?.onRecordingStop?.();
  config?.onUploadEnd?.();
  resetSpeechButton(config?.statusButton, config?.buttonLabel || "🎤 Speech");
}

// Push-to-talk driven by the browser SpeechRecognition API.
function startBrowserPushToTalk(config) {
  activePushToTalkContext = config?.context || activePushToTalkContext;
  config.onRecordingStart?.();
  logEvent("Browser push-to-talk started");
  // The inline push-to-talk (next to the message box) renders the transcript live into
  // the message field while the button is held. Overlay talk sends the transcript on
  // release instead, so it does not use this live rendering.
  const live = config?.context === "inline";
  const input = live ? selectors.messageInput : null;
  const existingValue = input?.value || "";
  const cursor =
    typeof input?.selectionStart === "number" ? Math.min(input.selectionStart, existingValue.length) : existingValue.length;
  const beforeText = existingValue.slice(0, cursor);
  const afterText = existingValue.slice(cursor);
  let committed = "";
  let provisional = "";
  let acceptedTranscript = "";

  const render = () => {
    if (!input) {
      return;
    }
    // Space the provisional tail off the committed words it follows, then space the
    // whole dictated region off the surrounding text so it never glues onto it.
    let region = committed;
    if (committed && provisional && !/\s$/.test(committed) && !/^\s/.test(provisional)) {
      region = `${committed} ${provisional}`;
    } else if (provisional) {
      region += provisional;
    }
    region = withRegionSpacing(beforeText, region, afterText);
    input.value = `${beforeText}${region}${afterText}`;
    const caret = beforeText.length + region.length;
    try {
      input.setSelectionRange(caret, caret);
    } catch (_) {
      // ignore selection errors
    }
    try {
      const lineHeight = parseFloat(window.getComputedStyle(input).lineHeight) || 20;
      const top = caret * lineHeight - input.clientHeight * 0.8;
      input.scrollTop = Math.max(0, Math.min(top, input.scrollHeight));
    } catch (_) {
      // ignore scroll errors
    }
    try {
      input.focus();
    } catch (_) {
      // ignore focus errors
    }
  };

  return startBrowserStt({
    onInterim: async (interim) => {
      // Show the transcript live while the button is held, as it is spoken. Only the
      // not-yet-committed tail is rendered (a restart re-delivering accepted text does
      // not duplicate it) and it only grows, so words accumulate instead of replacing
      // each other.
      if (live) {
        const tail = newTranscriptPortion((interim || "").trim(), acceptedTranscript);
        if (tail && tail.length > provisional.length) {
          provisional = tail;
          render();
        }
      }
    },
    onFinal: async (transcript) => {
      const text = (transcript || "").trim();
      const delta = newTranscriptPortion(text, acceptedTranscript);
      if (delta) {
        if (committed && !/\s$/.test(committed) && !/^\s/.test(delta)) {
          committed += " ";
        }
        committed += delta;
        acceptedTranscript = text.length > acceptedTranscript.length ? text : acceptedTranscript;
      }
      stopBrowserStt();
      if (live) {
        provisional = "";
        render();
      }
      config.onUploadEnd?.();
      logEvent(`Push-to-talk transcript: "${committed || ""}"`);
      await config.onTranscript?.(committed || "");
    },
  });
}

function stopBrowserPushToTalk(config) {
  activePushToTalkContext = null;
  logEvent("Browser push-to-talk stopped");
  stopBrowserStt();
  config?.onUploadEnd?.();
}

// Keep the screen awake while dictating so it does not turn off mid-sentence on
// phones. The Screen Wake Lock is only available over HTTPS and in secure contexts;
// when unsupported we simply skip it. A wake lock is released automatically when the
// tab loses visibility, so we drop our reference then instead of re-acquiring.
let dictationWakeLockSentinel = null;
let dictationWakeLockVisibilityHandler = null;

function canRequestWakeLock() {
  return typeof navigator !== "undefined" && typeof navigator.wakeLock?.request === "function";
}

async function requestDictationWakeLock() {
  if (dictationWakeLockSentinel || !canRequestWakeLock()) {
    return;
  }
  try {
    const sentinel = await navigator.wakeLock.request("screen");
    dictationWakeLockSentinel = sentinel;
    sentinel.addEventListener("release", () => {
      if (dictationWakeLockSentinel === sentinel) {
        dictationWakeLockSentinel = null;
      }
    });
    if (document.hidden) {
      releaseDictationWakeLock();
    }
    if (!dictationWakeLockVisibilityHandler) {
      dictationWakeLockVisibilityHandler = () => {
        if (document.hidden) {
          releaseDictationWakeLock();
        }
      };
      document.addEventListener("visibilitychange", dictationWakeLockVisibilityHandler);
    }
  } catch (_) {
    // Wake lock unavailable or rejected by the browser; dictation still works without it.
    dictationWakeLockSentinel = null;
  }
}

function releaseDictationWakeLock() {
  const sentinel = dictationWakeLockSentinel;
  dictationWakeLockSentinel = null;
  if (sentinel) {
    sentinel.release?.().catch(() => {});
  }
  if (dictationWakeLockVisibilityHandler) {
    document.removeEventListener("visibilitychange", dictationWakeLockVisibilityHandler);
    dictationWakeLockVisibilityHandler = null;
  }
}

function buildDictationConfig(options = {}) {
  const beforeCursor = options.beforeCursor ?? "";
  const afterCursor = options.afterCursor ?? "";
  const selectionStart = typeof options.selectionStart === "number" ? options.selectionStart : beforeCursor.length;
  const promptContext = options.promptContext || "";
  const targetInput = options.targetInput || selectors.messageInput;
  const statusButton = options.statusButton || selectors.speechBtn;
  const buttonLabel = options.buttonLabel || "🎤 Speech";
  return {
    mode: "dictation",
    context: "dictation",
    targetInput,
    beforeCursor,
    afterCursor,
    selectionStart,
    promptContext,
    onRecordingStart: () => {
      setDictationButtonState(statusButton, { text: "Stop", danger: true });
      requestDictationWakeLock();
    },
    onRecordingStop: () => {
      setDictationButtonState(statusButton, { text: "Processing...", disabled: true });
      releaseDictationWakeLock();
    },
    onUploadStart: () => {
      setDictationButtonState(statusButton, { text: "Transcribing..." });
    },
    onUploadEnd: () => {
      resetSpeechButton(statusButton, buttonLabel);
      releaseDictationWakeLock();
    },
    onTranscript: async (text) => {
      const transcript = text || "";
      let insertion = transcript;
      const needsSpaceBefore = beforeCursor && !/\\s$/.test(beforeCursor);
      if (needsSpaceBefore && !/^\\s/.test(transcript)) {
        insertion = ` ${transcript}`;
      }
      const input = targetInput;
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
      resetSpeechButton(statusButton, buttonLabel);
    },
  };
}

function buildPushToTalkConfig(context) {
  const setState = context === "overlay" ? setOverlayTalkState : setInlinePushState;
  const input = selectors.messageInput;
  const existingValue = input?.value || "";
  const selectionStart = typeof input?.selectionStart === "number" ? input.selectionStart : existingValue.length;
  const selectionEnd = typeof input?.selectionEnd === "number" ? input.selectionEnd : selectionStart;
  const beforeCursor = existingValue.slice(0, selectionStart);
  const afterCursor = existingValue.slice(selectionEnd);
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
      if (context === "inline") {
        let insertion = trimmed;
        const needsSpaceBefore = beforeCursor && !/\s$/.test(beforeCursor);
        if (needsSpaceBefore && !/^\s/.test(trimmed)) {
          insertion = ` ${trimmed}`;
        }
        const updatedValue = `${beforeCursor}${insertion}${afterCursor}`;
        if (input) {
          input.value = updatedValue;
          const caret = selectionStart + insertion.length;
          try {
            input.setSelectionRange(caret, caret);
          } catch (_) {
            // ignore selection errors
          }
          input.focus();
        }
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
    const stream = await getUserMediaWithFallback();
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

function resetSpeechButton(button = selectors.speechBtn, label = "🎤 Speech") {
  if (!button) return;
  button.disabled = false;
  button.textContent = label;
  button.classList.remove("btn-danger");
}

function setDictationButtonState(button, { text, disabled, danger }) {
  if (!button) return;
  if (typeof disabled === "boolean") {
    button.disabled = disabled;
  }
  if (typeof text === "string") {
    button.textContent = text;
  }
  if (typeof danger === "boolean") {
    button.classList.toggle("btn-danger", danger);
  }
}

async function handleSpeechButton() {
  if (state.captureConfig?.context === "dictation" && state.recording) {
    setDictationButtonState(selectors.speechBtn, { text: "Processing...", disabled: true });
    stopRecordingSession();
    resetSpeechButton(selectors.speechBtn, "🎤 Speech");
    return;
  }
  if (browserSttActive) {
    const browserConfig = state.browserSttConfig;
    setDictationButtonState(selectors.speechBtn, { text: "Processing...", disabled: true });
    stopBrowserDictation(browserConfig);
    // Dictation may have been started from a different button (e.g. the canvas), so
    // stopBrowserDictation only resets the button that started it. Reset this one too,
    // otherwise it stays stuck at "Processing...".
    resetSpeechButton(selectors.speechBtn, "🎤 Speech");
    return;
  }
  const input = selectors.messageInput;
  const existingValue = input?.value || "";
  const selectionStart = typeof input?.selectionStart === "number" ? input.selectionStart : existingValue.length;
  const selectionEnd = typeof input?.selectionEnd === "number" ? input.selectionEnd : selectionStart;
  const beforeCursor = existingValue.slice(0, selectionStart);
  const afterCursor = existingValue.slice(selectionEnd);
  const promptContext = beforeCursor ? beforeCursor.slice(-500) : "";
  const dictationConfig = buildDictationConfig({
    beforeCursor,
    afterCursor,
    selectionStart,
    promptContext,
  });
  state.browserSttConfig = dictationConfig;
  if (browserSttSupports()) {
    const started = await startBrowserDictation(dictationConfig);
    if (!started) {
      resetSpeechButton(selectors.speechBtn, "🎤 Speech");
    }
    return;
  }
  const started = await startRecordingSession(dictationConfig);
  if (!started) {
    resetSpeechButton(selectors.speechBtn, "🎤 Speech");
  }
}

export async function startDictationForTarget({ input, button }) {
  if (state.captureConfig?.context === "dictation" && state.recording) {
    setDictationButtonState(button, { text: "Processing...", disabled: true });
    stopRecordingSession();
    resetSpeechButton(button, state.captureConfig?.buttonLabel || "🎤 Dictate");
    return;
  }
  if (browserSttActive) {
    setDictationButtonState(button, { text: "Processing...", disabled: true });
    stopBrowserDictation(state.browserSttConfig);
    // Dictation may have been started from a different button (e.g. the chat speech
    // button), so stopBrowserDictation only resets the button that started it. Reset
    // this one too, otherwise it stays stuck at "Processing...". Use the configured
    // label for this button, not button.textContent (which currently reads "Stop").
    resetSpeechButton(button, state.browserSttConfig?.buttonLabel || "🎤 Dictate");
    return;
  }
  const targetInput = input || selectors.messageInput;
  if (!targetInput) {
    return;
  }
  const existingValue = targetInput.value || "";
  const selectionStart =
    typeof targetInput.selectionStart === "number" ? targetInput.selectionStart : existingValue.length;
  const selectionEnd = typeof targetInput.selectionEnd === "number" ? targetInput.selectionEnd : selectionStart;
  const beforeCursor = existingValue.slice(0, selectionStart);
  const afterCursor = existingValue.slice(selectionEnd);
  // Focus the target field before starting recognition. On Android the platform speech
  // recognizer inserts the transcript into the active input element, so if the last
  // focused field was the chat input the dictated text would land there instead of in
  // the requested target (e.g. the canvas editor). Focusing the target keeps it correct.
  try {
    targetInput.focus();
    if (typeof targetInput.setSelectionRange === "function") {
      targetInput.setSelectionRange(selectionStart, selectionEnd);
    }
  } catch (_) {
    // ignore focus/selection errors
  }
  const promptContext = beforeCursor ? beforeCursor.slice(-500) : "";
  const dictationConfig = buildDictationConfig({
    beforeCursor,
    afterCursor,
    selectionStart,
    promptContext,
    targetInput,
    statusButton: button,
    buttonLabel: button?.textContent || "🎤 Dictate",
  });
  state.browserSttConfig = dictationConfig;
  if (browserSttSupports()) {
    const started = await startBrowserDictation(dictationConfig);
    if (!started) {
      resetSpeechButton(button, button?.textContent || "🎤 Dictate");
    }
    return;
  }
  const started = await startRecordingSession(dictationConfig);
  if (!started) {
    resetSpeechButton(button, button?.textContent || "🎤 Dictate");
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
    const config = buildPushToTalkConfig(context);
    state.browserSttConfig = config;
    activePushToTalkContext = context;
    let started;
    if (browserSttSupports()) {
      started = await startBrowserPushToTalk(config);
    } else {
      started = await startRecordingSession(config);
    }
    if (!started) {
      setState("idle");
      activePushToTalkContext = null;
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
    activePushToTalkContext = null;
    if (activePointerId !== null && button.releasePointerCapture) {
      try {
        button.releasePointerCapture(activePointerId);
      } catch (_) {
        // ignore
      }
      activePointerId = null;
    }
    if (browserSttSupports()) {
      const config = state.browserSttConfig;
      config?.onRecordingStop?.();
      stopBrowserPushToTalk(config);
      return;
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
