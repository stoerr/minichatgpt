# Canvas-Modus (Feature-Beschreibung)

## Ziel
Ein optionaler Canvas-Modus soll pro Chat genau ein zentrales Dokument bereitstellen, das wie ein kollaboratives Arbeitsblatt funktioniert. Der Nutzer editiert primaer selbst im Canvas, die KI darf das Dokument ebenfalls bearbeiten und kann Änderungen kommentieren oder vorschlagen. Das Ganze soll sich am "Canvas" von ChatGPT orientieren: ein visuell dominanter Editor-Bereich mit klarer Trennung zwischen Chat und Dokument.

## Nutzerperspektive
- Ich starte oder oeffne eine Konversation und kann den Canvas-Modus einschalten.
- Im Canvas sehe ich ein einziges Dokument zu dieser Konversation.
- Ich kann den Text direkt im Canvas bearbeiten; mein Fokus bleibt auf dem Dokument.
- Die KI kann den Canvas ebenfalls aktualisieren (z.B. Text ersetzen, Abschnitte einfuegen, strukturieren).
- Die KI erklaert, was sie am Canvas geaendert hat, und kann Alternativen vorschlagen.
- Der Chat bleibt verfuegbar, aber der Canvas ist der primaere Arbeitsbereich.
- Im Canvas kann ich diktieren, um Text einzufuegen.

## Kernfunktionen
- Pro Chat genau ein Canvas-Dokument (keine Liste, keine Mehrfachdateien).
- Canvas kann ein- und ausgeblendet werden; Zustand pro Chat gespeichert.
- Markdown-Editor als Canvas.
- Letzte KI-Aktion rueckgaengig machen (Undo fuer KI-Edits).
- Zwei Bearbeitungswege:
  - Nutzer editieren direkt.
  - KI editiert nach Anfrage oder als Antwort auf ein Ziel.
- KI-Kommentare: kurze Aenderungszusammenfassung im Chat nach jedem KI-Edit.
- Diktat im Canvas (Mikrofon-Button oder Shortcut).

## Interaktion und Regeln
- Nutzer entscheidet, ob die KI editieren darf (Toggle oder explizite Aktion).
- KI-Edits sind nachvollziehbar (Aenderungsnotiz, optional Diff-Ansicht).
- Konflikte zwischen Nutzer-Edit und KI-Edit sollen vermieden werden:
  - KI darf nur auf den aktuellsten Stand editieren.
  - Bei veraltetem Stand wird der Nutzer gefragt oder ein Vorschlag (nicht direktes Ueberschreiben) erzeugt.

## UI-Skizze (konzeptionell)
- Links: Canvas-Editor (primaer, grosser Bereich).
- Rechts: Chat (sekundaer, z.B. kleinere Spalte oder Tab).
- Toolbar: "KI darf editieren", "Undo letzte KI-Aktion", "Export", "Canvas anzeigen/ausblenden".

## Kollisionserkennung bei parallelen Sitzungen
- Arbeitet dasselbe Chat/Canvas in mehreren Sitzungen, wird eine nicht-basierte Ueberschreibung des jeweils anderen Standes verhindert.
- Beim Speichern sendet der Client `base_canvas_updated_at` (den `canvas_updated_at`-Stand, auf dem die lokale Bearbeitung basiert). Ist der Server-Stand neuer, antwortet der PUT mit `409` und dem aktuellsten Canvas-Zustand; der Client zeigt einen Dialog.
- `canvas_updated_at` wird beim Schreiben auf **Mikrosekunden** gekuerzt (`truncatedTo(ChronoUnit.MICROS)`), damit der zurueckgegebene Wert exakt dem entspricht, was H2 (`TIMESTAMP WITH TIME ZONE`, 6 Nachkommastellen) speichert. Andernfalls wuerde die in Java genutzte Nanosekunden-Praezision nach dem H2-Round-Trip leicht abweichen und ein eigener Autosave faelschlich als Fremdaenderung (`409`) gelten.
- Zusaetzlich prueft der Client beim Zurueckkehren zur Seite (Tab wieder sichtbar / Fokus, Browser-Restore) nach laengerer Abwesenheit, ob sich der Canvas woanders geaendert hat: ohne ungespeicherte lokale Aenderungen wird still aktualisiert, mit ungespeicherten Aenderungen erscheint der Konflikt-Dialog. Ein laufender eigener Autosave blockiert diese Pruefung kurzzeitig (damit der eigene, gerade gespeicherte Stand nicht als Fremdaenderung missdeutet wird), und der Fokus-Check laeuft nur nach tatsaechlich verborgener Seite.
- Dialog-Optionen: **Eigene behalten** (ueberschreibt), **Ihre uebernehmen** (lokale Aenderungen verwerfen), **Versionshistorie oeffnen**, **Abbrechen**. Die fremde Version bleibt in der `canvas_versions`-Historie erhalten.
- Der AI-Pfad (`update_canvas`) sendet kein Base und unterliegt weiterhin last-write-wins.
- Nach einer Chat-Antwort setzt der Client seinen `base_canvas_updated_at` auf den `canvas_updated_at` der Antwort zurück, damit eine KI-Nutzervorschrift (oder ein vom Nutzer beim Chat mitsynchronisierten Stand) nicht beim naechsten Autosave faelschlich als Konflikt erscheint.
- Beim Senden einer Chat-Nachricht wird der Canvas nur dann in der DB aktualisiert, wenn sich der Inhalt tatsaechlich geaendert hat; ein unveraenderter Stand bump die `canvas_updated_at` nicht (verhindert die wiederkehrende Konfliktmeldung nach "Eigene behalten").
- Waehrend eine Chat-/KI-Anfrage laeuft (`state.loading`), wird ein eigener Autosave zurueckgestellt und erst nach Eintreffen der Antwort (wenn der Client sein `base_canvas_updated_at` ueber den KI-Stand resynct hat) nachgeholt. So erzeugt eine parallele KI-Edit derselben Sitzung keinen False-Positive-`409`.

## Versionshistorie
- Die `canvas_versions`-Historie haelt "bewusste Punkte" fest. Beim Autosave wird die jeweils neueste Version solange in-place ueberschrieben, bis mehr als 5 Minuten seit der letzten neu angelegten Version vergangen sind; erst dann entsteht ein neuer Historieneintrag. So erzeugt ein Schreib-Burst (Autosave-Ticks) nicht pro Tick einen Eintrag, sondern nur einen pro 5-Minuten-Intervall.
- KI-Edits werden grundsaetzlich als neuer Punkt angelegt. Eine Wiederherstellung aus der Historie legt ebenfalls immer neue Punkte an (implizites Sichern des aktuellen Stands + den wiederhergestellten Stand), damit die Historie nie umgeschrieben wird.

## Datenhaltung
- Canvas ist Teil der Konversation und wird zusammen mit dem Chat gespeichert.
- Undo der letzten KI-Aktion wird nur im Frontend gehalten (nicht persistiert).

## Offene Fragen
- Soll der Canvas automatisch mit der letzten KI-Antwort synchronisiert werden oder nur bei expliziter Aktion?
