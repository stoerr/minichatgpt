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

// ── Punctuation word expansion ────────────────────────────────────────────

/**
 * Spoken trigger words that the user can dictate to insert punctuation symbols,
 * in German and English. Entries are matched case-insensitively as whole words;
 * the exact spelling of the trigger is replaced by the symbol.
 */
const PUNCTUATION_WORDS = Object.freeze({
  // German
  "punkt": ".",
  "komma": ",",
  "fragezeichen": "?",
  "ausrufezeichen": "!",
  "doppelpunkt": ":",
  "semikolon": ";",
  "neue zeile": "\n",
  "neuer absatz": "\n\n",
  // English
  "period": ".",
  "full stop": ".",
  "comma": ",",
  "question mark": "?",
  "exclamation mark": "!",
  "exclamation point": "!",
  "colon": ":",
  "semicolon": ";",
  "new line": "\n",
  "new paragraph": "\n\n",
});

// Multi-word triggers must be matched first so "full stop" isn't split by "stop".
const PUNCTUATION_TRIGGERS = Object.freeze(
  Object.keys(PUNCTUATION_WORDS).sort((a, b) => b.length - a.length),
);

/**
 * Replace spoken punctuation trigger words with their symbols.
 *
 * Each trigger is matched case-insensitively as a whole word (so "Punkt" but not
 * "Punktzahl"), and replaced by the symbol. Leading/trailing whitespace around a
 * trigger is trimmed so a sentence break such as "Punkt" yields "..." rather than
 * ".... ". The symbol is followed by a single space unless it is a newline (which
 * already carries its own line break).
 */
export function expandPunctuationWords(text) {
  if (!text) {
    return text;
  }
  let expanded = text;
  for (const trigger of PUNCTUATION_TRIGGERS) {
    const symbol = PUNCTUATION_WORDS[trigger];
    expanded = expanded.replace(
      new RegExp(`\\b${escapeRegExp(trigger)}\\b`, "gi"),
      (match) => symbol,
    );
  }
  // Tidy whitespace around inserted symbols.
  // Each trigger replacement keeps surrounding whitespace, so we
  // strip spaces *before* each punctuation symbol, then ensure exactly one
  // space *after* it when followed by a word character.
  let result = expanded.replace(/\s+([.,!?;:])(?![\n])/g, "$1");   // strip all spaces before punctuation (but not newlines)
  result = result.replace(/([.,!?;:])(?=[A-Za-zÄÖÜäöüß])/g, "$1 "); // add space after punctuation before word
  return result
    .replace(/[ \t]+\n/g, "\n")                                       // strip space before newline
    .replace(/\n[ \t]+/g, "\n")                                       // strip space after newline
    .replace(/\n{3,}/g, "\n\n");                                      // normalise triple+ newlines to double
}

function escapeRegExp(str) {
  return str.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

