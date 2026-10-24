// Unit tests for the browser dictation fold logic.
//
// `interimFold` decides how a freshly-received (cumulative, often word-correcting)
// SpeechRecognition interim transcript replaces the live dictation text on screen. The
// `applyInterim`-style helper below mirrors the fold loop inside startBrowserDictation so
// we can exercise the reported duplicate-stacking bug end to end without a browser.
//
// Run with: node static/test/interim-fold.test.mjs

import assert from "node:assert/strict";
import { combineInterimSlots, expandPunctuationWords, interimFold } from "../js/interim-fold.js";

/**
 * Mirror of the fold loop in voice-controls.js: fold a raw cumulative transcript into the
 * live (committed + provisional) dictation text, returning the new field value.
 * `beforeText`/`afterText` are carried through untouched and only concatenated at the end.
 */
function makeDictation() {
  // `committed`/`provisional` hold the RAW recognizer transcript (unexpanded).
  // Punctuation trigger words are expanded only at render time, so the committed-prefix
  // strip in applyInterim compares raw-to-raw and stays exact even when a trigger word is
  // committed half-way and completed by a restart replay. A trailing newline from
  // "neue Zeile"/"new line" is likewise generated at render time, so it can survive
  // a commit instead of being stripped by trim().
  let committed = "";
  let provisional = "";
  const render = () => expandPunctuationWords(committed + provisional);
  const applyInterim = (raw) => {
    const fullRaw = (raw || "").trim();
    if (!fullRaw) {
      return render();
    }
    let delta = fullRaw;
    if (committed && fullRaw.toLowerCase().startsWith(committed.toLowerCase())) {
      delta = fullRaw.slice(committed.length).trim();
    }
    if (!delta) {
      return render();
    }
    // Keep committed well-formed: add a separator space when a new utterance follows a
    // frozen/committed one that lacks a trailing space (restart replay path). Putting it
    // in committed keeps `provisional` trimmed.
    if (committed && !/\s$/.test(committed) && !/^\s/.test(delta)) {
      committed += " ";
    }
    // The recognizer's cumulative transcript past `committed` is authoritative, so the
    // provisional region is simply that remainder (refinements replace, not stack).
    provisional = delta;
    return render();
  };
  const freeze = () => {
    if (!provisional) {
      return render();
    }
    if (committed && !/\s$/.test(committed) && !/^\s/.test(provisional)) {
      committed += " ";
    }
    committed += provisional;
    provisional = "";
    return render();
  };
  return { applyInterim, freeze, render };
}

// ---- interimFold: direct unit cases -------------------------------------

// A mid-word refinement must replace, not grow into a duplicate.
assert.deepEqual(
  interimFold("Grund", "grundlegende"),
  { replace: "Grund".length, tail: "grundlegende" },
  "mid-word refinement replaces the whole shown word"
);

// A whole already-final word being superseded by a corrected spelling.
assert.deepEqual(
  interimFold("grundlegende", "grundlegende"),
  { replace: "grundlegende".length, tail: "grundlegende" },
  "identical transcript replaces shown (no-op rebuild)"
);

// Growth with new words still replaces the whole shown, because the pending dictation
// span is rebuilt from the recognizer's (cumulative) text each time.
assert.deepEqual(
  interimFold("Hallo", "Hallo Welt"),
  { replace: "Hallo".length, tail: "Hallo Welt" },
  "new words arrive as part of the cumulative transcript and replace the span"
);

// Empty inputs behave as "clear"/"empty".
assert.deepEqual(interimFold("", "neu"), { replace: 0, tail: "neu" }, "empty shown starts fresh");
assert.deepEqual(interimFold("alt", ""), { replace: 3, tail: "" }, "empty next clears shown");

// ---- combineInterimSlots: multi-slot delivery ----------------------------
// The browser spreads the running transcript across several slots and opens a new slot for
// each segment. The correct running text is the concatenation of ALL non-final slots
// (0i:"hallo guten" + 1i:" Tag" = "hallo guten Tag"); taking only the last slot is the bug
// that made earlier words vanish until the final. Replays the exact delivery sequence
// captured in the activity-log for "hallo guten Tag ich freue mich".
const slot = (transcript, isFinal = false) => ({ isFinal, [0]: { transcript } });
{
  const events = [
    // [0] slot0                     [1] slot1                          => expected running text
    [["hallo"]],
    [["hallo"]],
    [["hallo"], [" guten"]],
    [["hallo"], [" guten Tag"]],
    [["hallo guten"], [" Tag"]],
    [["hallo guten Tag"]],
    [["hallo guten Tag"], [" ich"]],
    [["hallo guten Tag"], [" Ich freue"]],
    [["hallo guten Tag"], [" ich freue mich"]],
    [["hallo guten Tag ich"], [" freue mich"]],
    [["hallo guten Tag ich freue"], [" mich"]],
    [["hallo guten Tag ich freue mich"]],
  ].map((slots) => slots.map(([t, isFinal]) => slot(t, isFinal)));

  const running = events.map((results) => combineInterimSlots(results, 0));
  const expected = [
    "hallo",
    "hallo",
    "hallo guten",
    "hallo guten Tag",
    "hallo guten Tag",
    "hallo guten Tag",
    "hallo guten Tag ich",
    "hallo guten Tag Ich freue",
    "hallo guten Tag ich freue mich",
    "hallo guten Tag ich freue mich",
    "hallo guten Tag ich freue mich",
    "hallo guten Tag ich freue mich",
  ];
  assert.deepEqual(running, expected, "running text concatenates all slots");
  // The sequence must not lose words: each step is a continuation of the previous one,
  // never a regression where earlier words disappear (the reported symptom). The browser
  // may transiently re-capitalise a word ("ich" -> "Ich") or move a word-boundary between
  // slots while refining, so compare case-insensitively; those cosmetic flickers resolve
  // when the utterance goes final.
  const norm = (s) => s.toLowerCase();
  for (let i = 1; i < running.length; i += 1) {
    const t = norm(running[i]);
    assert.ok(
      t.startsWith(norm(running[i - 1])),
      `step ${i} drops earlier words ("${running[i - 1]}" -> "${running[i]}")`
    );
  }
}

// combineInterimSlots must honour resultIndex (after a keepAlive restart the recognizer
// re-delivers earlier slots; only the fresh ones form the new interim) and must ignore
// final slots when building the running interim text.
{
  const slots = [slot("hallo", true), slot(" guten"), slot(" Tag")];
  assert.equal(combineInterimSlots(slots, 1), "guten Tag", "final slot0 is skipped, resultIndex trims re-delivered prefix");
  assert.equal(combineInterimSlots(slots, 0), "guten Tag", "final slots never enter the interim text");
}

// ---- end-to-end fold: the real bug report transcript ---------------------
// The recognizer iteratively refines words; without folding this stacks "Grund grundlegen
// grundlegende" and repeats the tail forever. After folding, the field at any instant must
// never contain a repeated word from a refinement of the same utterance.
{
  const d = makeDictation();
  const steps = [
    "Grund",
    "grundlegen",
    "grundlegende",
    "grundlegende Tätigkeit",
    "grundlegende Tätigkeit als",
    "grundlegende Tätigkeit als soft",
    "grundlegende Tätigkeit als Software",
    "grundlegende Tätigkeit als Softwareentwickler",
    "grundlegende Tätigkeit als Softwareentwickler ist",
    "grundlegende Tätigkeit als Softwareentwickler ist mir",
    "grundlegende Tätigkeit als Softwareentwickler ist mir schon",
    "grundlegende Tätigkeit als Softwareentwickler ist mir schon möglich",
  ];
  // The field at every instant must equal the recognizer's cumulative text exactly: a
  // refinement of the current utterance replaces the previous interim, it never stacks
  // ("Grund grundlegende") or drops the new words.
  for (const t of steps) {
    assert.equal(d.applyInterim(t), t, `live field matches cumulative transcript "${t}"`);
  }
}

// ---- restart replay: committed text is re-delivered and must be dropped -----
{
  const d = makeDictation();
  d.applyInterim("Hallo Welt");
  d.freeze(); // "Hallo Welt" committed, provisional empty
  // The recognizer restarts and re-sends the committed text plus a new word.
  assert.equal(d.applyInterim("Hallo Welt Mars"), "Hallo Welt Mars", "restart replay keeps committed and appends the new word");
}

// ---- caret relocation: freeze then continue in a new position ------------
// After the user clicks elsewhere, the current provisional is frozen into committed and a
// fresh region continues at the new caret; later interims must not re-deliver the frozen
// text again (only freeze() is exercised here; the caret math lives in voice-controls.js).
{
  const d = makeDictation();
  d.applyInterim("grundlegende");
  assert.equal(d.freeze(), "grundlegende", "freezing commits the provisional text");
  assert.equal(
    d.applyInterim("Tätigkeit"),
    "grundlegende Tätigkeit",
    "after relocating, only the new region grows and no earlier text is duplicated"
  );
}

// ---- regression: partial punctuation trigger committed, then completed -------
// The recognizer can freeze a region in the middle of a multi-word trigger ("full"
// without "stop" yet) and a keepAlive restart then re-delivers the completed trigger
// ("Hallo full stop Welt"). Previously expansion ran inside applyInterim on the whole
// cumulative text, so the re-delivered "Hallo. Welt" no longer started with the
// committed "Hallo full" and the whole transcript was duplicated. Keeping committed raw
// and expanding only at render keeps the prefix strip exact, so this must not happen.
{
  const d = makeDictation();
  d.applyInterim("Hallo full");
  assert.equal(d.render(), "Hallo full", "an unfinished trigger word is shown literally");
  d.freeze(); // caret move / final commits the partial trigger RAW
  assert.equal(d.render(), "Hallo full", "partial trigger is committed raw");
  // Restart re-delivers the completed trigger plus a new word.
  const shown = d.applyInterim("Hallo full stop Welt");
  assert.equal(shown, "Hallo. Welt", "completed trigger expands without duplicating the committed partial word");
}

// ---- regression: dictation can end on a newline ------------------------------
// "neue Zeile"/"new line" produce trailing newlines via expansion. Those used to be
// stripped by .trim() in applyInterim/onFinal, so a paragraph break at the very end of
// a dictation was always lost. Because newlines are generated at render time (not
// stored raw), a trailing newline now survives both the interim and the commit.
{
  const d = makeDictation();
  d.applyInterim("Ende neue Zeile");
  assert.equal(d.render(), "Ende\n", "provisional trailing newline is preserved");
  d.freeze();
  assert.equal(d.render(), "Ende\n", "committed trailing newline is preserved");
}

console.log("All interim-fold tests passed.");

// ---- expandPunctuationWords: German trigger words ------------------------

assert.equal(
  expandPunctuationWords("mach weiter punkt"),
  "mach weiter.",
  "German 'punkt' → period"
);

assert.equal(
  expandPunctuationWords("hallo komma wer ist da"),
  "hallo, wer ist da",
  "German 'komma' → comma with space"
);

assert.equal(
  expandPunctuationWords("wer ist da fragezeichen"),
  "wer ist da?",
  "German 'fragezeichen' → question mark"
);

assert.equal(
  expandPunctuationWords("guck mal ausrufezeichen"),
  "guck mal!",
  "German 'ausrufezeichen' → exclamation mark"
);

assert.equal(
  expandPunctuationWords("hallo neue zeile wie geht es dir"),
  "hallo\nwie geht es dir",
  "German 'neue zeile' → newline"
);

assert.equal(
  expandPunctuationWords("erst der titel neuer absatz dann der text"),
  "erst der titel\n\ndann der text",
  "German 'neuer absatz' → double newline"
);

// ---- expandPunctuationWords: English trigger words ------------------------

assert.equal(
  expandPunctuationWords("continue period"),
  "continue.",
  "English 'period' → period"
);

assert.equal(
  expandPunctuationWords("hello comma who is there"),
  "hello, who is there",
  "English 'comma' → comma with space"
);

assert.equal(
  expandPunctuationWords("what is that question mark"),
  "what is that?",
  "English 'question mark' → question mark"
);

assert.equal(
  expandPunctuationWords("look exclamation mark"),
  "look!",
  "English 'exclamation mark' → exclamation mark"
);

assert.equal(
  expandPunctuationWords("new line"),
  "\n",
  "English 'new line' → newline"
);

assert.equal(
  expandPunctuationWords("new paragraph"),
  "\n\n",
  "English 'new paragraph' → double newline"
);

// ---- expandPunctuationWords: case handling --------------------------------

assert.equal(
  expandPunctuationWords("hallo Punkt"),
  "hallo.",
  "Capitalized trigger 'Punkt'"
);

assert.equal(
  expandPunctuationWords("hallo PUNKT"),
  "hallo.",
  "Upper-case trigger 'PUNKT'"
);

assert.equal(
  expandPunctuationWords("hallo Punkt neues Kapitel"),
  "hallo. neues Kapitel",
  "Punkt replaced, space added after period (capitalization is done by LLM finish)"
);

// ---- expandPunctuationWords: whole-word boundary --------------------------

assert.equal(
  expandPunctuationWords("Punktzahl"),
  "Punktzahl",
  "trigger inside another word is not replaced"
);

assert.equal(
  expandPunctuationWords("Kommas"),
  "Kommas",
  "German 'komma' inside 'Kommas' is not replaced"
);

// ---- expandPunctuationWords: mixed DE + EN --------------------------------

assert.equal(
  expandPunctuationWords("hallo period punkt comma new line wie"),
  "hallo..,\nwie",
  "Mixed English and German triggers (both 'period' and 'punkt' → '.')"
);

// ---- expandPunctuationWords: consecutive punctuation ----------------------

assert.equal(
  expandPunctuationWords("was punkt punkt was"),
  "was.. was",
  "consecutive periods are not deduplicated"
);

assert.equal(
  expandPunctuationWords("hallo komma Welt"),
  "hallo, Welt",
  "comma before capitalized word gets trailing space"
);

// ---- expandPunctuationWords: edge cases -----------------------------------

assert.equal(
  expandPunctuationWords(""),
  "",
  "empty string returns empty"
);

assert.equal(
  expandPunctuationWords(null),
  null,
  "null returns null"
);

assert.equal(
  expandPunctuationWords("keine trigger hier"),
  "keine trigger hier",
  "no triggers means unchanged text"
);

assert.equal(
  expandPunctuationWords("doppelpunkt"),
  ":",
  "standalone colon trigger is just the symbol"
);

assert.equal(
  expandPunctuationWords("semikolon"),
  ";",
  "standalone semicolon trigger is just the symbol"
);

assert.equal(
  expandPunctuationWords("hallo new line new paragraph ende"),
  "hallo\n\nende",
  "consecutive newlines normalised to double by tidy pass"
);

console.log("All expandPunctuationWords tests passed.");
