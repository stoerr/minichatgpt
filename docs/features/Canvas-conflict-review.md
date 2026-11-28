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

## Zweiter False-Positive: Eigener Autosave vs. KI-Edit (Fix umgesetzt)

**Symptom (berichtet nach erstem Fix):** Die KI aendert den Canvas, der Nutzer
bearbeitet daraufhin den Canvas und bekommt sofort "Canvas changed in another
session", obwohl wieder nur eine Sitzung offen ist.

**Ursache:** Der Nutzer kann waehrend einer laufenden Chat-/KI-Anfrage
(`state.loading`) weiter in den Canvas tippen. Ein 600-ms-Autosave sendet dann
ein PUT mit dem **veraalteten** `baseCanvasUpdatedAt` (vor der KI-Edit), waehrend
der Server den KI-Edit laengst committet hat (`canvas_updated_at = T_ai >
base`). Der Server lehnt mit `409` ab — obwohl der "Konflikt" die eigene KI-Edit
derselben Sitzung ist, kein Fremdzugriff. Der bisherige `canvasSaveInFlight`-Guard
deckt nur den Check-/Autsave-Race ab, nicht diesen KI-Schreib-Race.

**Fix (clientseitig, in `static/js/canvas.js`):**
1. **Save-Deferral:** `saveCanvasNow` bricht ab und merkt sich
   `canvasSaveDeferredWhileLoading`, solange `state.loading` true ist (ausser bei
   `forceOverwrite`). Damit wird waehrend einer KI-Anfrage kein PUT mit veraaltetem
   Base abgeschickt.
2. **Base-Resync + Flush:** Sobald die Chat-/KI-Antwort eintrifft, resynct
   `applyCanvasFromChatResponse` den Base ueber den KI-Stand hinaus und spuelt den
   verschobenen Save (via `setTimeout(0)`, nachdem `state.loading` wieder false
   ist) mit dem korrekten Base.
3. **LastSaved-Sync:** `applyCanvasFromChatResponse` setzt `lastSavedCanvasMarkdown`
   auf den KI-Inhalt, damit der KI-Stand nicht als "ungespeicherte lokale
   Aenderung" gilt und `checkCanvasForExternalChanges` keinen Folge-Dialog anzeigt.

Damit erzeugt die eigene parallele KI-Edit keinen False-Positive-`409` mehr;
echte Fremdaenderungen (zweite Sitzung, `canvas_updated_by = "user"`) zeigen den
Dialog weiterhin korrekt.

## Dritter False-Positive: Nanosekunden- vs. Mikrosekunden-Praezision (Fix umgesetzt)

**Symptom (berichtet, nur bei Remote-Server; lokal nur gelegentlich):** Der Nutzer
editiert in einem einzigen Fenster den Canvas; jeder Autosave liess faelschlich den
Konflikt-Dialog aufpoppen.

**Ursache (Praezisions-Mismatch, serverseitig):** Java `clock.instant()` liefert
Nanosekunden-Praezision (9 Nachkommastellen), H2 `TIMESTAMP WITH TIME ZONE` speichert
aber nur **Mikrosekunden** (6 Stellen) und **rundet auf die naechste Mikrosekunde**.
Beispiel aus dem Log eines False-409:

- Client-Base: `2026-11-28T09:58:03.029494574Z` (aus der PUT-Antwort, volle Nano-Praezision)
- H2-Ruecklesewert:  `2026-11-28T09:58:03.029495Z`   (gerundet)

Der Konflikt-Check `conversation.canvasUpdatedAt.isAfter(base)` sieht dann den eigenen,
gerade gespeicherten Stand als "neuer" als das zurueckgesendete Base (eine Mikrosekunde
spaeter) → `409` → Dialog. Da jeder Autosave den Timestamp neu setzt und der Client den
Base immer aus der vorherigen PUT-Antwort (Nano) nimmt, wiederholt sich der Mismatch bei
jedem Schreibvorgang. Lokal trafen die Zeitwerte oft so, dass sie abrundeten und das
gleiche Ergebnis lieferten; remote (andere Uhrzeit/Precision im Betrieb) schlug es zu.

**Fix (serverseitig, `ConversationService.updateCanvas`):** Der Canvas-Zeitstempel wird
beim Schreiben auf Mikrosekunden gekuerzt
(`clock.instant().truncatedTo(ChronoUnit.MICROS)`). Damit ist der Wert, den der Client
als Base zurueckbekommt, **identisch** mit dem, was H2 speichert; der Round-Trip ist
verlustfrei und der False-409 verschwindet. Keine Browser-Zeit ist beteiligt — alle
Werte kommen vom Server.

## Nicht umgesetzte / optionale Ergaenzungen

- **Fix C (Server):** `canvas_updated_at` nur noch bumpen, wenn sich der Markdown
  tatsaechlich geaendert hat (`changed`). Reduziert unnoetige Konflikt-Fenster, loest
  aber den Praezisions-Race nicht allein. Mittlere Prioritaet, wenn gewuenscht.

