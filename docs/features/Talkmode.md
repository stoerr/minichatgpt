# Talk Mode Specification (Voice-Only, Auto VAD)

## Goal

Add a "Talk mode" that enables hands-free speech capture using the browser SpeechRecognition API for voice activity
detection (VAD), while keeping actual transcription with `/api/transcribe`. The existing "Voice mode" (push/hold) stays;
this is an additional auto-detect mode that is active only while its overlay is open.

## UI/Controls

- Entry point: open the Talk overlay (e.g., beside Voice Mode); Talk mode runs only while the overlay is visible.
- When active, start SpeechRecognition to listen for `speechstart`/`speechend` for VAD; ignore recognition text.
- Add a "Speaker mode" switch inside Talk mode:
    - **On** (default for speakers): pause/mute VAD during active TTS playback to avoid feedback loops.
    - **Off** (headphones): keep VAD active during TTS so the user can interrupt by speaking over the assistant.
- Indicators: status text/icon for listening vs paused (during TTS when speaker mode is on) and for
  processing/transcribing, as well as during detected speech segments of the user.

## Configurable reply pause

The silence the user must hold before a completed utterance is dispatched is a global setting
("Talk mode pause before reply", default 3 seconds, `state.talkPauseMs` / `minichatgpt_talk_pause_ms`).
Shorter pauses (e.g. thinking mid-sentence) are ignored.

## Capture & Transcription Flow

1. Talk overlay opened → start SpeechRecognition for VAD (non-continuous is acceptable if more reliable).
2. On `speechstart`, mark `vadActive = true` and start a timer.
3. On `speechend`, compute total voiced duration; only proceed if > 2 seconds (threshold to avoid false positives and to
   qualify as an interruption signal). If `speechend` does not fire, fire the interruption path 2 seconds after
   `speechstart` while the assistant is speaking (do not wait for `speechend` in that case).
4. If qualified:
    - Stop any ongoing TTS playback (unless already stopped).
    - Stop recognition temporarily, collect a short real audio recording (MediaRecorder) for the utterance window, and
      POST it to `/api/transcribe` (include `conversation_id` and prompt context as today).
    - Insert the transcript into the input or auto-send per current overlay rules (re-use existing
      dictation/push-to-talk callbacks where possible).
5. Resume recognition after upload completes (unless Talk overlay was closed).

## Interruption Behavior

- Trigger: voiced segment > 2s while assistant is speaking.
- Actions:
    - Immediately halt TTS playback.
    - Mark the current assistant message as interrupted.
    - Update the conversation in the database:
        - If the spoken portion already rendered has ≥ 5 words, truncate the assistant message to that spoken prefix
          plus `"..."`.
        - If < 5 words have been spoken, discard the assistant message entirely.
    - UI should refresh to reflect the truncated/removed assistant message and the user’s new utterance (transcript).
    - Allow the user transcript to send normally (per existing auto-send flow).

## Prompt Context & Headphone Handling

- When collecting audio for `/api/transcribe`, include:
    - `conversation_id` (for history/system prompt context) as today.
    - `prompt_context` derived from current input pre-cursor text (as implemented in dictation flow).
- Speaker mode on: suspend VAD during TTS playback; resume after playback ends.
- Speaker mode off: keep VAD active during TTS to allow interruption.

## Error & Recovery

- If SpeechRecognition errors, show a toast/log and offer a retry/restart without breaking other speech features.
- If MediaRecorder or transcription fails, surface an alert/log entry and continue listening.
- Ensure Talk mode can be toggled off cleanly, stopping recognition and any pending timers.

## Persistence & State

- New state fields:
    - `talkModeEnabled` (tied to overlay visibility), `speakerModeEnabled`, `vadActive`, `vadTimer`,
      `interruptedAssistantId?`.
- Reuse existing TTS state to know when playback is active.
- When truncating/removing assistant messages, persist via the existing API path for conversation updates (or add a
  lightweight endpoint if needed).

## Non-Goals / Constraints

- Do not use browser recognition text; only `speechstart`/`speechend` as voice activity signals.
- Do not alter existing push-to-talk/overlay flows except to share helpers for transcription and TTS control.
- Keep changes isolated to frontend + a minimal backend hook for message truncation if one doesn’t already exist.
