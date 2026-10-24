// Unit tests for the browser dictation fold logic.
//
// `interimFold` decides how a freshly-received (cumulative, often word-correcting)
// SpeechRecognition interim transcript replaces the live dictation text on screen. The
// `applyInterim`-style helper below mirrors the fold loop inside startBrowserDictation so
// we can exercise the reported duplicate-stacking bug end to end without a browser.
//
// Run with: node static/test/interim-fold.test.mjs

import assert from "node:assert/strict";
import { combineInterimSlots, interimFold } from "../js/interim-fold.js";

/**
 * Mirror of the fold loop in voice-controls.js: fold a raw cumulative transcript into the
 * live (committed + provisional) dictation text, returning the new field value.
 * `beforeText`/`afterText` are carried through untouched and only concatenated at the end.
 */
function makeDictation() {
  let committed = "";
  let provisional = "";
  const applyInterim = (raw) => {
    const full = (raw || "").trim();
    if (!full) {
      return "";
    }
    let delta = full;
    if (committed && full.toLowerCase().startsWith(committed.toLowerCase())) {
      delta = full.slice(committed.length).trim();
    }
    if (!delta) {
      return "";
    }
    // Keep committed well-formed: add a separator space when a new utterance follows a
    // frozen/committed one that lacks a trailing space (restart replay path). Putting it
    // in committed keeps `provisional` trimmed so interimFold's invariant holds.
    if (committed && !/\s$/.test(committed) && !/^\s/.test(delta)) {
      committed += " ";
    }
    const { replace, tail } = interimFold(provisional, delta);
    const kept = Math.max(0, provisional.length - replace);
    provisional = provisional.slice(0, kept) + tail;
    return committed + provisional;
  };
  const freeze = () => {
    if (!provisional) {
      return committed;
    }
    if (committed && !/\s$/.test(committed) && !/^\s/.test(provisional)) {
      committed += " ";
    }
    committed += provisional;
    provisional = "";
    return committed;
  };
  return { applyInterim, freeze };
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

console.log("All interim-fold tests passed.");
