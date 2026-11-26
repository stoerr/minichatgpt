# Canvas Konflikt-Dialog: Review & Funktionsweise

Datum: 2026-11-26. Branch: `develop` (`4f86be9`).

Dieses Dokument beschreibt, wie der Canvas-Konflikt-Dialog gegenwaertig funktioniert,
dokumentiert den gefundenen False-Positive-Fehler (Konflikt-Dialog obwohl nur eine
Sitzung, keine KI, nur getippt wurde) und die Fix-Vorschlaege.

## Zweck des Mechanismus

Der Konflikt-Dialog schuetzt davor, dass zwei Sitzungen (zwei Tabs/geraete) denselben
Canvas gleichzeitig ueberschreiben. Dazu wird in der Datenbank der Zeitpunkt
`canvas_updated_at` gefuehrt; ein PUT mit einem veralteten `base_canvas_updated_at`
wird mit `409 Conflict` abgelehnt.

## So funktioniert es gegenwaertig

### Server (`ConversationService.updateCanvas`)
- `PUT /api/conversations/{id}/canvas` sendet `{ canvas_markdown, base_canvas_updated_at }`.
- Konflikt-Check: ist `baseCanvasUpdatedAt != null` und
  `conversation.canvasUpdatedAt.isAfter(base)`, wird die Schreiboperation mit
  `CanvasConflictException` abgewiesen; der Controller liefert `409` plus den
  aktuellen Canvas-Zustand.
- Sonst wird geschrieben. `canvas_updated_at` wird **bei jedem Schreibzugriff** neu
  gesetzt (`Instant`-Präzision). Nur die Versionshistorie (`recordCanvasVersionIfConscious`)
  haengt an der `changed`-Prufung (ob sich der Markdown wirklich geaendert hat).

### Client (`static/js/canvas.js`)
- `baseCanvasUpdatedAt`: der Server-Zeitpunkt, auf dem die lokale Bearbeitung basiert.
- Autosave: Eingabe (`handleCanvasInput`) → `scheduleCanvasSave` (600 ms Debounce) →
  `saveCanvasNow` → `putCanvas`. Bei Erfolg wird `baseCanvasUpdatedAt` auf die
  PUT-Antwort gesetzt (Zeile ~698). Bei `409` erscheint der Konflikt-Dialog.
- `checkCanvasForExternalChanges`: laeuft, wenn die Seite wieder sichtbar wird
  (`visibilitychange`) oder das Fenster Fokus erhaelt (`window.focus`), gedrosselt
  auf 10 s. Es holt die Konversation und vergleicht `canvas_updated_at` mit
  `baseCanvasUpdatedAt` (String-Gleichheit). Ungleich + ungespeicherte lokale Aenderungen
  → Konflikt-Dialog; ungleich + keine lokalen Aenderungen → stiller Uebernahme
  (`adoptServerCanvas`).
- Dialog: **Eigene behalten** (ueberschreibt, `forceOverwrite`), **Ihre uebernehmen**
  (lokal verwerfen), **Versionshistorie**, **Abbrechen**. Fremde Version bleibt in der
  `canvas_versions`-Historie.
- `baseCanvasUpdatedAt` wird ausserdem resynct in `applyCanvasFromChatResponse`
  (nach Chat-Antworten/KI-`update_canvas`) und in `loadCanvasFromConversation`.

## Gefundener Fehler: False-Positive durch eigenen In-Flight-Save

**Symptom (berichtet):** Konflikt-Dialog erscheint, obwohl nur EINE Sitzung offen ist,
keine KI den Canvas aendert und der Nutzer einfach nur in den Canvas tippt.

**Ursache (Race-Condition, rein clientseitig):** `checkCanvasForExternalChanges`
kann laufen, waehrend der **eigene** Autosave-PUT noch in der Luft ist. Ablauf:

1. Nutzer tippt → `canvasDirty = true`, 600-ms-Timer gesetzt.
2. Timer feuert → `saveCanvasNow()` startet den PUT; der Request ist **in-flight**
   (fetch gestartet, Antwort noch nicht da). Der Server committet schon und setzt
   `canvas_updated_at` auf `T2`. `baseCanvasUpdatedAt` ist noch das alte `T1`.
3. Ein `window.focus`-/`visibilitychange`-Check laeuft (der bisherige `focus`-Handler
   feuert auch bei blossem Fokussieren waehrend des Tippens; gedrosselt auf 10 s).
4. `hasUnsaved = true`, weil `canvasDirty` noch true ist (es wird erst gesetzt, wenn
   das `await` in `saveCanvasNow` aufloest).
5. Der Konversations-Fetch liest `serverCanvasUpdatedAt = T2` — den **eigenen**, noch
   nicht zurueckgeschriebenen Save. `T2 !== T1` (`baseCanvasUpdatedAt`).
6. Ungleich + unsaved → **faelschlicher Konflikt-Dialog.** Die "fremde Aenderung" ist
   die eigene, gerade gespeicherte.

Dadurch war eine zweite Sitzung oder eine KI-Edit **nicht** noetig — der vorherige Fix
`f4a726c` hat nur die Chat-/KI-Ursache verlorener Base-Timestamps behoben, nicht diesen
eigenen In-Flight-Race.

## Fix (umgesetzt)

Clientseitig, in `static/js/canvas.js`:

1. **In-Flight-Guard:** ein `canvasSaveInFlight`-Flag wird in `putCanvas` vor dem Fetch
   gesetzt und in `finally` zurueckgesetzt. `checkCanvasForExternalChanges` bricht frueh
   ab, solange ein Save in der Luft ist.
2. **Fokus-Haertung:** Der `window.focus`-Handler prueft den Canvas nur noch, wenn das
   Dokument zuvor tatsaechlich verborgen war (`document.hidden`), also der Nutzer wirklich
   weg und wieder da war — nicht bei blossem Fokussieren waehrend des Tippens. Der
   `visibilitychange`-Zweig (`!document.hidden`) bleibt unveraendert.
3. Damit ist der False-Positive durch den eigenen in-flight Save beseitigt, waehrend
   echte Fremdaenderungen (zweite Sitzung) weiterhin korrekt den Dialog ausloesen.

Keine Server-Aenderung noetig.

## Nicht umgesetzte / optionale Ergaenzungen

- **Fix C (Server):** `canvas_updated_at` nur noch bumpen, wenn sich der Markdown
  tatsaechlich geaendert hat (`changed`). Reduziert unnoetige Konflikt-Fenster, loest
  aber den In-Flight-Race nicht allein (eine echte Aenderung bump weiterhin). Mittlere
  Prioritaet, wenn gewuenscht.
- **Fix B (Robustheit):** Der `===`-String-Vergleich ist mit voller `ISO_INSTANT`-Praezision
  konsistent (beide Werte durchlaufen denselben Server-Round-Trip), daher aktuell kein Bug.
  Falls gewuenscht: auf `Instant.parse`-Vergleich umstellen. Niedrige Prioritaet.
