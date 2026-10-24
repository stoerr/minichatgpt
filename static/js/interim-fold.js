// Fold a freshly-recognised interim transcript into the live dictation text we are
// already showing, `shown`. The browser re-sends its (mostly cumulative) transcript on
// every onresult, but it also refines words it already sent: an interim can grow from
// "Grund" to "grundlegende" (same word, better match). That must REPLACE what is on
// screen, not be appended, or we get "Grund grundlegende". Since `shown` is always a
// prefix of the recognizer's cumulative text (trimmed, no trailing space), replacing it
// wholesale with `next` is always correct, so that is all we do.
//
// Returns { replace, tail } describing how to update `shown`: drop `replace` characters
// from its end, then append `tail`.
export function interimFold(shown, next) {
  const shownTrimmed = (shown || "").trim();
  const nextTrimmed = (next || "").trim();
  return { replace: shownTrimmed.length, tail: nextTrimmed };
}

// Reconstructs the running interim text from an onresult event's slots, starting at
// `resultIndex`. The recognizer spreads the transcript across several slots: slot 0 holds
// the first words (kept provisional, rewritten as recognition improves), and a new slot is
// opened for each further segment. The correct running text is therefore the
// concatenation of ALL non-final slot transcripts ("hallo guten" + " Tag" = "hallo guten
// Tag"), not just the last slot — the last slot alone loses the earlier words every time a
// new slot opens, and they only come back when the utterance goes final.
//
// `slots` is an iterable of the results from `event.resultIndex` onward; each element has
// `isFinal` and `[0].transcript` (or just `transcript`), mirroring SpeechRecognitionResult.
// Returns the trimmed running interim text ("" when there is none).
export function combineInterimSlots(slots, resultIndex = 0) {
  let text = "";
  let i = 0;
  for (const res of slots) {
    if (i < resultIndex) {
      i += 1;
      continue;
    }
    i += 1;
    const transcript = res?.[0]?.transcript || res?.transcript || "";
    if (!res?.isFinal && transcript) {
      text += `${transcript.trim()} `;
    }
  }
  return text.trim();
}
