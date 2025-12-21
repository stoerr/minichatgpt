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

## Datenhaltung
- Canvas ist Teil der Konversation und wird zusammen mit dem Chat gespeichert.
- Undo der letzten KI-Aktion wird nur im Frontend gehalten (nicht persistiert).

## Offene Fragen
- Soll der Canvas automatisch mit der letzten KI-Antwort synchronisiert werden oder nur bei expliziter Aktion?
