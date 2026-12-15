# MiniChatGPT - Funktionsueberblick (Nutzersicht)

Diese App ist eine schlanke Weboberflaeche fuer Chat-Projekte, in der du
Gespräche organisierst, Dokumente anhaengst und optionale Sprachfunktionen nutzt.
Sie richtet sich an Nutzer, die mehrere Themen sauber trennen und Gespräche
spaeter wiederfinden moechten.

## Start und Zugang
- Beim Start wirst du nach einem Zugriffstoken gefragt.
- Das Token wird lokal gespeichert, damit der Login beim naechsten Start schneller ist.

## Projekte und Konversationen
- Du legst Projekte an, um Themenbereiche zu trennen.
- In jedem Projekt kannst du mehrere Konversationen starten, um einzelne Chat-Verlaeufe zu verwalten.
- Neue Konversationen erhalten nach der ersten Antwort einen KI-generierten Titel (Summarizer-Modell, aus erster Nutzernachricht und Antwort). Schlaegt die Generierung fehl, bleibt der lokale Titel aus den ersten 5 Woertern der Nachricht.
- Der Zauberstab-Button (🪄) neben dem Chat-Titel erzeugt den KI-Titel aus erster Nutzernachricht und erster Antwort des aktiven Pfads neu; liefert die KI keinen Titel, bleibt der bisherige.
- Du kannst Konversationen umbenennen, loeschen, verschieben oder verdichten (Compact).
- Die Konversationen in der Seitenleiste sind echte Links (`/project/&lt;id&gt;/chat/&lt;id&gt;`): Ein normaler
  Klick navigiert wie bisher in der Seite, waehrend ein Klick mit Modifikator (Cmd/Ctrl/Shift) oder die
  mittlere Maustaste die Konversation in einem neuen Fenster bzw. Tab oeffnet.
- Das Projekt, das zu einer Konversation gehoert, wird im Chatkopf angezeigt.
- In der Projektansicht laesst sich die Projekt-System-Prompt ueber einen Maximieren-Button (⤢) als
  fast bildschirmfuellendes Overlay (hoher z-Index) gross bearbeiten; die Eingabe wird live
  zurueckgeschrieben und "Done" schliesst das Overlay.

## Chatten und Verlauf
- Im Chatfenster siehst du Nachrichten in chronologischer Reihenfolge.
- Du kannst neue Nachrichten senden und bestehende Verlaeufe weiterfuehren.
- Jede Nachricht hat ein "⤢"-Icon (Maximieren): Es laedt die Nachricht in das Chat-Eingabefeld zum
  Bearbeiten und oeffnet dieses als bildschirmfuellende Textarea (Absenden erzeugt wie beim
  Bleistift-Icon einen neuen Zweig). Bei Assistenten-Nachrichten, die als Markdown gerendert werden,
  wechselt ein Doppelklick in den Bearbeitungsmodus.
- Eine fruehere Nutzernachricht kann per Bleistift-Icon (✎) bearbeitet und mit "Send" erneut
  eingereicht werden; das erzeugt einen neuen Zweig (Branch) in der Konversation. Auch ein
  Assistenten-Beitrag kann so bearbeitet werden: Der bearbeitete Text wird als Assistenten-Nachricht
  uebernommen (Rolle bleibt erhalten, keine Neu-Generierung), und die nachfolgenden Nachrichten der
  Konversation bleiben erhalten — der bearbeitete Beitrag wird also von den bereits vorhandenen
  Folge-Nachrichten gefolgt.
- Mit dem "Export"-Button (Header) wird die ganze Konversation als validen OpenAI-Chat-Completion-
  Request (JSON) heruntergeladen: Modell, Nachrichtenverlauf und die Konversations-Einstellungen.
- Bei jedem Assistenten-Beitrag gibt es ein Kopieren-Icon (📋); nach dem Kopieren in die Zwischenablage
  zeigt der Button kurzzeitig ein gruenes Haekchen (✓) als Rueckmeldung (bei Fehler ein rotes Kreuz ✗).
- Assistenten-Beitraege werden als Markdown gerendert; Zitate (Zeilen, die mit "> " beginnen) werden
  als Blockzitat dargestellt: mit Einrueckung, getoentem Hintergrund und farbigem linken Rand.
- Das Chat-Eingabefeld passt sich automatisch seinem Inhalt an: Es waechst mit dem getippten Text mit
  (Inhalt plus zwei zusaetzliche Zeilen), ist aber begrenzt auf 75% der Bildschirmhoehe; darueber
  hinaus scrollt der Text innerhalb des Felds. Nach dem Senden oder Abbrechen kehrt es zur
  Standardgroesse zurueck.
- Neben dem Chat-Eingabefeld gibt es einen Maximieren-Button (⤢): Er oeffnet den Editor als Overlay,
  das fast den gesamten Bildschirm einnimmt (hoher z-Index, ueber allen Dialogen). Der eingegebene Text
  wird live zurueckgeschrieben; "Done" schliesst das Overlay.
- Ein Such-Agent kann optional zugeschaltet werden (Schalter im Eingabebereich).
  Sein Ergebnis-Dialog rendert Frage und Antwort als Markdown (mit hervorgehobenen
  Code-Bloecken und Listen).
- OpenAI-Responses-Reasoning bleibt ueber Nutzer-Turns erhalten: Die verschluesselten Reasoning-Items der letzten Antwortrunde werden gespeichert und vor der Assistenten-Antwort wieder in den Kontext gesendet (nur fuer neue Nachrichten; bearbeitete Antworten verwerfen sie).
- Mehrere **read-only** Tool-Aufrufe innerhalb einer einzigen Modell-Runde werden parallel und threadsafe ausgefuehrt (z. B. mehrere gleichzeitige `ask_search_agent`-Websuchen): Die Aufrufe einer Runde entstehen atomar auf demselben Konversationsstand und sind daher unabhaengig voneinander. Ergebnisse werden in der urspruenglichen Aufruf-Reihenfolge zurueckgereiht, damit der Eingabestrom deterministisch bleibt; `search_tool_runs` wird threadsafe gesammelt. Zustandsaendernde Tools (`update_canvas`, `save_memory`) laufen weiterhin serial, damit ihre gemeinsamen Schreibzugriffe sich nie ueberlappen. Ueber Runden hinweg (Folge-Tools, die auf Vorergebnissen aufbauen) bleibt die Ausfuehrung weiterhin serial, da diese sich aufeinander beziehen. Nur der OpenAI-Responses-Pfad ist parallelisiert; der Spring-AI-Chat-Completions-Pfad bleibt faktisch serial.
- Gesendet wird ueber den Send-Button oder per Umschalt+Enter; die Enter-Taste allein fuegt eine neue Zeile ein und sendet nicht.
- Der Chat ist nicht horizontal verschiebbar: Die Nachrichten-Blöcke passen sich der Panel-Breite an; lange Code-Zeilen scrollen innerhalb des Blocks. Tabellen (auch in Advisor-Popovers und der Suchagent-Antwort) werden auf die Seitenbreite begrenzt: Ihre Zellinhalte brechen um, sodass schmale Tabellen auf die verfuegbare Breite schrumpfen; nur falls der Inhalt nicht teilbar ist, scrollt die Tabelle horizontal innerhalb des Blocks.
- Bei einem internen Fehler (Exception in den Services) liefert der Server die Exception als `detail`-Feld der JSON-Fehlerantwort zurueck (Klasse + Meldung statt nur "Internal Error"), damit das Modell/der Aufrufer den echten Fehler sieht. Der vollstaendige Stack Trace erscheint nur im Server-Log, nie in der Antwort. Die Fehlerantwort wird immer als JSON gesendet, unabhaengig vom Medientyp der fehlgeschlagenen Anfrage; bricht der Client die Verbindung ab (z. B. abgebrochener Ressourcen-Download), antwortet der Server mit 204 No Content statt mit einem 500-Fehler.
- Das aktive Projekt und die aktive Konversation werden im URL-Pfad kodiert (`/project/&lt;id&gt;` bzw. `/project/&lt;id&gt;/chat/&lt;id&gt;`). Beim Neuladen oder Teilen der Seite wird dieselbe Konversation wieder geoeffnet.
- Beim Auswaehlen eines Chats oder Projekts (auch ueber die Suche oder "New Conversation") wird ein Eintrag in der Browser-Historie angelegt, sodass man mit den Zurueck-/Vorwaerts-Buttons zwischen den zuletzt besuchten Projekten und Konversationen umschalten kann. Interne Aktualisierungen (z. B. nach einer neuen Antwort) schreiben nur die URL um, ohne die Historie zu fuellen.

## Advisors
- Die Advisors sind pro Projekt getrennt konfigurierbar: Jedes Projekt hat seine eigene Liste an Advisors (Standard: Kritiker, Ideen-Streuer, Faktenpruefer, standardmaessig ausgeschaltet). Beim Wechsel des aktiven Projekts bzw. der Konversation werden die Advisors des jeweiligen Projekts geladen.
- Die Advisors lassen sich ueber das Zahnrad-Icon (⚙) am linken Rand des Advisor-Balkens, direkt neben den Advisor-Icons, konfigurieren: hinzufuegen, bearbeiten, loeschen oder auf Standardwerte zuruecksetzen.
- Das Konfigurations-Icon ist erreichbar, solange ein Projekt aktiv ist (ausgewaehlt oder eine Konversation geoeffnet). Ohne aktives Projekt wird der Advisor-Balken komplett ausgeblendet, da Advisors pro Projekt konfiguriert werden.
- Die Advisors erhalten die System-Prompt des aktiven Projekts, damit sie denselben Kontext wie der Haupt-Chat haben. Die Projekt-System-Prompt wird als erste System-Nachricht uebergeben, danach folgen Canvas (System-Nachricht) und die Konversation. Die Advisor-Prompt wird als letzte User-Nachricht angehaengt, damit der Prefix fuer Prompt-Caching bei allen Advisor-Aufrufen eines Chat-Requests gleich bleibt.
- Sind im Canvas-Editor Inhalte vorhanden und der Canvas ist aktiviert, erhalten die Advisors den Canvas-Inhalt als System-Nachricht (analog zum Haupt-Chat), damit sie ihn beim Analysieren referenzieren koennen.
- Jeder Advisor kann einzeln ein- bzw. ausgeschaltet werden (Standard: ausgeschaltet). Ausgeschaltete Advisors werden im Advisor-Balken ausgegraut angezeigt mit einem kleinen ✕-Badge und analysieren keine Nachrichten automatisch. Man kann jedoch auf das Icon klicken, um eine einmalige manuelle Analyse auszulösen. Der Umschalter befindet sich im Konfigurationsfenster und wird erst beim Speichern (&quot;Save &amp; Close&quot;) wirksam. Im Kopf der Tabelle erlaubt eine Dreizustands-Checkbox links von &quot;Icon&quot; (alle an / alle aus / teils an), alle Umschalter auf einmal zu- bzw. abzuschalten: Ist keiner oder nur ein Teil an, schaltet ein Klick alle an; sind bereits alle an, schaltet ein Klick alle aus. &quot;Reset Defaults&quot; laedt die Standard-Advisors nur in das Konfigurationsfenster (ohne Datenbank-Schreibzugriff); erst das Speichern mit &quot;Save &amp; Close&quot; uebernimmt die Aenderungen tatsaechlich.
- Im Konfigurationsfenster hat jede Icon-Zelle einen kleinen ✨-Button (&quot;Generate icon&quot;): Er fragt die Standard-KI ueber einen kurzen One-Shot-Aufruf nach 25 zu den Advisors passenden Emoji-/Symbol-Zeichen (z. B. 🧐 💡 ⚠️ 🔧) und zeigt sie in einem Popup als 5x5-Auswahlraster an; ein Klick auf eines der Vorschlaege traegt es in das Icon-Feld ein (Cancel/Escape schliesst, ohne zu uebernehmen).
- Das Konfigurationsfenster-Tabelle hat schmale Spalten (Icon und Loeschen passen sich dem Inhalt an, der Name ist ein Viertel so breit wie die System-Prompt-Spalte). Das System-Prompt-Textfeld waechst automatisch mit seinem Inhalt (maximal 10 Zeilen, dann wird gescrollt).
- Das Advisor-Ergebnisfenster (der Tipp eines Advisors) wird als breites Fenster angezeigt: viermal so breit wie Bootstrap-Popovers bisher, aber nie breiter als der Bildschirm (bei Bedarf wird es nach links verschoben, damit es nicht ueber den rechten Bildschirmrand hinausragt).
- Ein Advisor-Tipp gilt nur dann als vorhanden (&quot;aktiv&quot; markiert, gelbes Icon), wenn die Antwort mehr als 5 Zeichen umfasst. Bei kuerzeren Antworten (z. B. nur &quot;OK&quot;) wird das Icon neutral angezeigt, aber ein Klick oeffnet trotzdem das Ergebnisfenster mit der Antwort.
- Das Advisor-Ergebnisfenster ist ein interaktiver Chat: Unten sitzt ein einzelzeiliges Eingabefeld mit &quot;Send&quot;-Button zum Stellen einer Frage an den Advisors; fruchere Fragen bleiben editierbar und koennen mit &quot;↻ run&quot; erneut beantwortet werden. Das Fenster bleibt beim Senden per Enter bzw. Klick geoeffnet und schliesst sich erst per Escape, Klick auf das ✕-Icon in der Titelleiste oder Klick ausserhalb. Es kann nahezu die volle Bildschirmhoehe einnehmen und wird bei Bedarf so verschoben, dass es nicht ueber den oberen bzw. rechten Bildschirmrand hinausragt. Die Senden-/Rerun-Buttons stehen rechts neben ihren Texteingabefeldern auf derselben Zeile. Ein Klick auf &quot;↻ run&quot; schliesst das Fenster nicht und das Icon des laufenden Advisors behaelt waehrend der Analyse seine aktive Hervorhebung.

## Suche
- Eine Suche durchsucht alle Projekte und Konversationen und findet Nachrichten,
  deren Inhalt den Suchbegriff enthaelt (Volltextsuche im Nachrichten-Inhalt).
- Ein Dropdown oberhalb der Ergebnisse erlaubt die Auswahl eines einzelnen Projekts
  oder "Alle Projekte" (Standard); die Suche wird dann auf das gewaehlte Projekt eingeschraenkt.
- Treffer werden je Konversation gruppiert; zunaechst wird nur der erste Treffer einer
  Konversation angezeigt. Ein Button "Zeige alle (N)" klappt die weiteren Treffer auf
  bzw. wieder zu. Ein Klick auf einen Treffer oeffnet die zugehoerige Konversation,
  und das aktive Projekt in der Seitenleiste wird dabei mit aktualisiert.
- Die Suchbegriffe werden raumnormalisiert: Folgen von Leerzeichen, Tabs und
  Zeilenumbruechen werden in Treffer und Suchbegriff wie ein einzelnes Leerzeichen
  behandelt, sodass z. B. ein abgebrochener Zeilenumbruch eine Suche nicht stoert.
- Die Suche ist unabhängig von der Gross-/Kleinschreibung: Ein Suchbegriff findet
  Treffer ungeachtet der Schreibweise im Nachrichteninhalt.

## Dokumente pro Projekt
- Du kannst Text- oder Markdown-Dateien in ein Projekt hochladen.
- Die Dokumente sind projektbezogen und dienen als Kontext fuer spaetere Chats.

## Sprachfunktionen
- Speech: einzelnes Sprechen und Transkribieren zum Absenden.
- Push-to-talk: kurze Aufnahmen per Knopfdruck.
- Voice Mode: Overlay fuer laengere sprachbasierte Bedienung.
- Talk Mode: Freihand-Dialog, bei dem Transkription und TTS zusammenarbeiten.
- TTS (Text-to-Speech) kann aktiviert werden, um Antworten vorlesen zu lassen.
- Jeder Assistant-Text hat einen "Vorlesen"-Button (Lautsprecher-Symbol): Die Nachricht wird
  satzweise ueber die Browser-TTS vorgelesen, der gerade gesprochene Satz gelb hervorgehoben
  (mit gelbem Puls als Ersatz, wenn der Satz nicht exakt im gerenderten Markdown gefunden wird)
  und die Nachricht automatisch in den sichtbaren Bereich gescrollt (ueber denselben
  `#message-<id>`-Anker, den auch die globale Suche nutzt). Ein erneuter Klick stoppt das
  Vorlesen und entfernt die gelbe Markierung; der Vorlesen-Button existiert auch auf
  Nutzernachrichten.
- Klick in den Text einer gerade vorgelesenen Nachricht setzt das Vorlesen beim angeklickten
  Satz fort (nicht bei Textauswahl, Links oder Buttons). Auch der Canvas hat einen
  Vorlesen-Button (Lautsprecher in der Canvas-Leiste) mit derselben Hervorhebung und demselben
  Klick-zum-Fortsetzen im gerenderten Markdown.
- Beim Vorlesen wird der sichtbare Text vorgelesen, die Markdown-Syntax selbst aber nicht
  ausgesprochen: `*`, `**`, `_`, `#`, `>`, Inline-Code, Links, Listenmarker und Tabellen-Syntax
  (Umgrenzungs-`|` und Trennzeilen) werden entfernt.
  Ueberschriften (`#`) werden als eigene Einheit mit einer kurzen Pause davor und danach
  vorgelesen; ein `<br>` wird durch eine kleine Pause ersetzt statt ausgesprochen zu werden.
- Diktiert Text wird mit einem Leerzeichen vor und hinter dem diktierten Textstueck
  eingefuegt (sofern dort nicht schon eines steht), damit es nicht am umgebenden Text klebt.
- Push-to-talk bricht nicht mehr von selbst ab: Solange die Taste gehalten wird, startet
  die Browser-Spracherkennung nach einem unerwarteten Ende automatisch neu.
- Wenn die Spracherkennung einen Fehler meldet, der nicht von einem Ende-Ereignis gefolgt
  wird, wird der Zustand automatisch zurueckgesetzt, damit Speech- und Push-to-talk-Button
  weiterhin ansprechbar bleiben und nicht erst nach einem Neuladen der Seite wieder
  funktionieren.
- Die Diktat-Erkennung (Browser-Spracherkennung) ersetzt den abgeschickten Text nicht, sondern
  haengt neu Gesprochenes an: bereits erkannte und eingefuegte Textteile werden nicht erneut
  eingefuegt, auch wenn die Erkennung kumulative Ergebnisse oder Neustarts liefert.
- Ereignisse der Browser-Spracherkennung (Start, Ende, Neustart, Transkripte) werden im
  Aktivitaets-Log protokolliert.
- Diktat-Transkripte werden waehrend des Sprechens live als provisorischer Text eingefuegt
  (interim results) und nach jeder finalen Erkennung am Einfuegepunkt uebernommen; jeder
  gesprochene Abschnitt wird angehaengt statt vorherige Abschnitte zu ersetzen, und der
  provisorische Text waechst kontinuierlich, statt sich wortweise selbst zu ueberschreiben.
- Der laufende Text wird aus allen Slots des Spracherkennungs-Ergebnisses zusammengesetzt
  (die Erkennung verteilt den Transkript ueber mehrere Slots und oeffnet fuer jedes neue
  Wort/Segment einen weiteren), sodass fruehere Woerter beim Oeffnen eines neuen Slots nicht
  verschwinden und erst beim finalen Ergebnis zurueckkehren.
- Waehrend des Diktats kann an eine beliebige andere Stelle im Feld geklickt werden; das Diktat
  setzt dort an der neuen Cursorposition fort, ohne die Spracherkennung neu zu starten.
- Waehrend des Diktats werden festgelegte Ausloeser-Woerter in Satzzeichen umgewandelt
  (z. B. "Punkt" → ".", "Komma" → ",", "fragezeichen" → "?", "full stop" → ".", "new line" → "\n").
  Die Umschreibung erfolgt in Echtzeit (live) und ist unabhaengig von der Sprache der Erkennung.
- Nach Beendigung des Diktats kann ein optionaler LLM-Finish-Durchgang aktiviert werden, der
  Grossschreibung, Zeichensetzung und Satzanfaenge im fertigen Text korrigiert; er nutzt den
  bestehenden `/api/advisor`-Endpunkt mit einem kurzen One-Shot-Aufruf und laeuft erst nach
  dem Ende der Spracherkennung.
- Beide Funktionen (Wort-Umschreibung und LLM-Finish) lassen sich in den Einstellungen einzeln
  aktivieren bzw. deaktivieren; die Wort-Umschreibung wie auch das LLM-Finish sind standardmaessig
  aktiv.
- Zur Diagnose werden die rohen Events der Browser-Spracherkennung (onresult mit resultIndex und
  allen Slots, inklusive Neustart-/Wiederholungs-Lieferung) sowie die daraus abgeleiteten
  interim-/final-Schritte des Diktats im Aktivitaets-Log protokolliert.
- Das Eingabefeld wird beim Diktat automatisch gescrollt, sodass der gerade eingefuegte Text
  sichtbar bleibt.
- Das Diktat fuegt in das Ziel-Feld ein, ueber dem der Diktat-Button liegt (Chat-Eingabe oder
  Canvas-Editor), nicht in ein anderes Eingabefeld.
- Wird eine laufende Diktat-Erkennung ueber einen anderen Button gestoppt als den, ueber den sie
  gestartet wurde (z. B. Diktat auf dem Canvas, Stop ueber den Chat-Speech-Button), wird auch der
  gestoppte Button wieder zurueckgesetzt statt bei "Processing..." haengen zu bleiben.
- Die Nachricht wird ueber den "Send"-Button verschickt, ohne dass die Seite neu geladen wird
  (das Formular verhindert seine native Neuauslieferung).
- Push-to-talk zeigt beim gehaltenen Button (inline) das Transkript ebenfalls live in der
  Chat-Eingabe an.

## UI und Bedienung
- Sidebar und Chatbereich sind getrennt; die Trennlinie ist mit der Maus verschiebbar.
- Auf schmalen/Mobil-Bildschirmen brechen die Buttons der oberen Navigationsleiste
  (Hide Sidebar, Hide Navbar usw.) linksbuendig in mehrere Zeilen um, statt die
  Seite ueber den rechten Rand hinauszudruecken.
- Die Sidebar kann ein- und ausgeklappt werden.
- Breite und Status der Sidebar werden lokal gespeichert.
- Beim Oeffnen einer Unterhaltung wird der Chatverlauf am Anfang (erste
  Nutzernachricht) angezeigt; das aktive Projekt und die aktive Unterhaltung
  werden in der Sidebar wieder in den sichtbaren Bereich gescrollt.
- Eine frei verschiebbare Navigationsleiste springt zu vorherigen/naechsten Nachrichten,
  zum Anfang bzw. Ende des Verlaufs und bleibt beim Scrollen immer sichtbar (auch mobil).
  Sie ist relativ zum sichtbaren Bildschirm fixiert: Auf Android-Chrome bleibt sie am Ort
  des Nutzers, statt von Tastatur/Adressleiste verschoben zu werden, und bewegt sich nur durch Ziehen von Hand.
- Im gestapelten (Mobil-)Layout springt "Zum Anfang" stufenweise nach oben: erst zur aktuellen
  (obersten sichtbaren) Chat-Nachricht, dann zur ersten Nutzernachricht, dann zum Canvas (falls aktiviert)
  und schliesslich ganz nach oben. "Nach unten" spiegelt das: vom oberen Rand erst zum Canvas
  (falls aktiviert), dann zur ersten Nutzernachricht, danach zur jeweils naechsten Chat-Nachricht.
  Im Desktop-Layout springt "Zum Anfang" direkt zum Anfang des Verlaufs.
- Ein Aktivitaets-Log zeigt Ereignisse und kann kopiert oder geloescht werden.
- Das Aktivitaets-Log protokolliert nach jeder Chat-Antwort die von der OpenAI-API
  gemeldeten Token-Zahlen (Prompt-/Completion-/Total-Tokens), sofern sie geliefert werden.
- Nach einer KI-Aenderung am Canvas laesst sich diese mit "Undo AI" zuruecksetzen; der Button
  wechselt dann kurzzeitig zu "Redo AI", um die KI-Version wiederherzustellen und zu vergleichen.
  Sobald man danach selbst im Canvas etwas aendert, wird "Redo AI" wieder zum bekannten "Undo AI".
- Der Canvas-Editor hat zwei Darstellungen: Waehrend der Eingabe ist er eine Textarea; sobald er den
  Fokus verliert (z. B. beim Klick in den Chat) und der Mauszeiger die Textarea fuer 3 Sekunden
  verlassen hat, wird der Inhalt als gerendertes Markdown angezeigt. Solange der Zeiger noch ueber der
  Textarea liegt (oder man wieder hineinklickt), bleibt der Editor aktiv, damit man seinen Text
  ungestoert lesen kann.
  Ein Doppelklick auf die gerenderte Ansicht wechselt zurueck in den Editor (ein einfacher Klick tut dies
  nicht, damit man den Text einfach markieren und kopieren kann).
- Im Canvas-Kopf gibt es einen Maximieren-Button (⤢): Er oeffnet den Canvas als fast
  bildschirmfuellendes Overlay (hoher z-Index) und uebernimmt die aktuelle Darstellung — ist der
  Canvas gerade als gerendertes Markdown sichtbar, bleibt das Overlay im Markdown-Modus (Doppelklick
  oder "Edit"-Button wechselt dort zur Textarea); sonst erscheint die Textarea. Die Eingabe wird live
  zurueckgeschrieben und "Done" schliesst das Overlay, ohne den Modus des Canvas dahinter zu veraendern.
  Beim Doppelklick in die gerenderte Ansicht wird der Editor so gescrollt, dass der unter dem Klickpunkt
  liegende Teil des Markdowns (auf Blockebene) ungefaehr unter der Mausposition bleibt, sodass man
  direkt an der richtigen Stelle weiterarbeiten kann. Dabei wird der Cursor in den angeklickten Block
  gesetzt (an die zum Klickpunkt passende Stelle im Quelltext). Da die Textarea lange Zeilen umbricht,
  wird die Scroll-Position umbrichtbewusst (zeilenorientiert) berechnet, damit nicht zu tief gescrollt wird.
  Beim Wechsel in die gerenderte Ansicht (Blur) wird umgekehrt die gerenderte Ansicht so gescrollt,
  dass sie ungefaehr der Stelle entspricht, an der man zuvor im Editor gearbeitet hat (verankert am
  Block, in dem der Cursor stand).
  Wird eine Konversation mit Canvas-Inhalt geoeffnet (auch beim Neu- bzw. Neuladen der Seite), wird der
  Canvas gleich in der gerenderten Markdown-Ansicht dargestellt; ein leeres Canvas bleibt als Textarea.
- Der "Print"-Button druckt ausschliesslich den Canvas-Inhalt: Es oeffnet sich ein eigenes Fenster mit
  dem gerenderten Markdown (mit sauberer Drucktypografie für Ueberschriften, Code, Blockzitate und
  Tabellen) und der Druckdialog des Browsers; nur der Canvas wird gedruckt, nicht die restliche Seite.
- Der "History"-Button oeffnet eine Versionshistorie des Canvas: Je Version werden Versionsnummer, Autor
  ("you" bei eigenen Bearbeitungen), Zeitpunkt sowie ein Vorschau-/Rohansicht-Umschalter und ein
  "Restore"-Button angezeigt. "Restore" speichert zunaechst den aktuellen Arbeitsstand implizit als neue
  Version (so geht nichts verloren) und setzt den Canvas dann auf die gewaehlte Version zurueck (und speichert
  sie direkt, ohne als ungespeichert zu markieren); ein "Clear history"-Button leert die Versionsliste.
  Jeder Eintrag kann ein Textlabel erhalten: Doppelklick auf das Label oeffnet ein Eingabefeld, Enter speichert,
  Esc (oder Verlassen des Feldes) verwirft die Aenderung. Ein leeres Label entfernt die Beschriftung.
- Beim Oeffnen einer Konversation werden Canvas-Historie-Eintraege aelter als `CANVAS_HISTORY_PURGE_AFTER_DAYS`
  (Standard 30 Tage) geloescht, aber nur, wenn die Konversation mehr als `CANVAS_HISTORY_PURGE_MIN_ENTRIES`
  (Standard 50) Eintraege hat. Der neueste Eintrag bleibt immer erhalten; gelabelte Eintraege werden ebenfalls geloescht.
  Eine neue Version wird bei eigenen Bearbeitungen erzeugt, sobald die letzte Aenderung min. 20 s
  zurueckliegt (KI-Aenderungen erzeugen immer eine neue Version).
- Arbeitet dasselbe Chat/Canvas in mehreren Sitzungen, werden fremde Aenderungen beim Speichern nicht
  mehr stilleueberschrieben: Der Client sendet beim Speichern seinen `base_canvas_updated_at`-Stand;
  ist der Canvas auf dem Server neuer (es hat also eine andere Sitzung gespeichert), antwortet der
  Server mit 409 und der Client zeigt einen Konflikt-Dialog mit den Optionen "Eigene behalten"
  (ueberschreibt; die fremde Version bleibt in der Historie), "Ihre uebernehmen" (lokale Aenderungen
  verwerfen), "Versionshistorie oeffnen" und "Abbrechen". Zusaetzlich wird beim Zurueckkehren zur Seite
  nach laengerer Abwesenheit (Tab-Wechsel zurueck, Browser-Restore) der Server-Stand erneut geprueft:
  ohne ungespeicherte lokale Aenderungen wird still aktualisiert, sonst erscheint derselbe Dialog.
  Der AI-Pfad (`update_canvas`) bleibt last-write-wins.
- Die Hoehe des Canvas-Editors startet bei 75% der Bildschirmhoehe (bzw. dem tatsaechlich
  verfuegbaren Platz, wenn weniger sichtbar ist) und laesst sich ueber einen Trennpunkt darunter
  mit der Maus/am Touchgeraet frei in der Hoehe verstellen (mind. 120 px).
  Bei einer Neuzeichnung (z. B. nach einer KI-Aenderung) waechst er automatisch mit, damit der
  Inhalt passt — begrenzt auf den sichtbaren Platz (Canvas plus Kopfleiste ragen nie aus dem
  Fenster heraus; bei kleineren Fenstern wird er entsprechend kleiner).
- Die gerenderte Canvas-Ansicht scrollt nicht unnötig horizontal: Lange Code-Zeilen oder Tabellen
  werden auf die Panel-Breite begrenzt (Zellinhalte brechen um), statt die Ansicht seitlich zu
  verschieben; nur falls ein Inhalt nicht teilbar ist, scrollt er innerhalb des Blocks.

## Einstellungen
- Ein Settings-Dialog erlaubt die Anpassung von Optionen wie dem Speech-System-Prompt.
- Die Talk-Mode-Pause vor der Antwort (wie lange der Nutzer still sein muss, bevor eine Aeuesserung
  abgeschickt wird) ist global einstellbar (Standard: 3 Sekunden) und gilt fuer beide
  Erkennungspfade (Web-Speech-API und Android-VAD).
- Talk Mode und Push-to-talk erfassen das Mikrofon mit Echo-Unterdrueckung, Rauschunterdrueckung und
  automatischer Verstaerkungsregelung; faellt das Gerät ohne diese Optionen aus, wird mit
  Standardeinstellungen erneut versucht.
- Die VAD-Erkennung ignoriert Frames unterhalb einer Energie-Schwelle (Rauschboden), damit das Echo
  der Assistenten-Stimme nicht als Sprache des Nutzers gewertet wird; Barge-in (Unterbrechen der
  Antwort durch Sprechen) ist zusaetzlich durch eine Cooling-Periode und eine Echo-Prüfung abgesichert.
- Die VAD-Kette (Android-Pfad) nutzt ein AudioWorklet statt des veralteten ScriptProcessorNode:
  Anti-Alias-Tiefpass (2. Ordnung Butterworth, 7 kHz), Downsampling auf 16 kHz und int16-Konvertierung
  laufen jetzt im Audio-Rendering-Thread; die VAD-Entscheidung (WebRTC-GMM, Recorder, Timer) bleibt
  im Hauptthread. Der Tiefpass verhindert, dass hohe Frequenzen in das 8-kHz-Nyquistband des VAD aliassen.
  Browser ohne AudioWorklet fallen auf den bisherigen ScriptProcessor-Pfad zurueck.
- Die Talk-Mode-Aufnahme wird nur lokal im Browser gepuffert und erst nach Ende der Aeuesserung einmal
  an den Server zur Spracherkennung uebertragen — waehrend "User speaking" leuchtet, laeuft keine
  Uebertragung. Im Talk-Overlay zeigt ein eigener "Transcribing…"-Indikator (Badge, das wie die
  Sprech-Indikatoren mitfaerbt) die **Verarbeitungsphase** an: auf dem Android-VAD-Pfad, sobald die
  Audiodaten tatsaechlich an die STT gesendet und verarbeitet werden; auf dem Web-Speech-Pfad ab dem
  Ende des Sprechens bis die Antwort des Assistenten eintrifft.
- Im Talk-Overlay leuchtet der "User speaking"-Badge **gruen**, sobald tatsaechlich eine Stimme erkannt
  wird (lokale VAD bzw. Web-Speech-Sprechstart), Status "User speaking…", und **gelb**, sobald der
  Sprechzug beendet ist, das Transkript aber noch nicht an die API uebergeben ist: waehrend der
  "Talk mode pause before reply"-Stille (Web-Speech-Pfad, Status "Waiting for reply…") bzw. während der
  Audiodaten-Uebertragung an die STT-API (Android-VAD-Pfad, Upload laeuft). Damit sieht man sofort,
  ob gerade gesprochen wird oder ob nur noch auf die Uebergabe/Verarbeitung gewartet wird; auf dem
  Web-Speech-Pfad gibt es keine Server-STT, dort zeigt gruen das Sprechen, gelb die Pause und
  "Transcribing…" (blau) die tatsaechlich laufende API-Anfrage (bis die Antwort eintrifft). Alle
  eingeschalteten Badges bleiben mindestens 0.5 s sichtbar, damit kurze
  Zustaende (z. B. ein kurzes "Transcribing…") nicht unerkennbar flackern.
  "User speaking" erlischt unabhaengig vom Chat-Aufruf, sobald das Sprechen endet (gruen aus).
  Auf dem Web-Speech-Pfad erfolgt der Umschalt Gruen→Gelb deterministisch ueber einen Still-Timer
  (~0.5 s nach dem letzten Sprachnergebnis), statt sich auf die (browserabhaengig unzuverlaessige)
  "speechend"-Meldung zu verlassen — so bleibt "User speaking" nicht versehentlich gruen, solange
  die Pause vor der Antwort laeuft. Beginnt der Nutzer in der Gelb- oder Blau-Pause erneut zu
  sprechen (onspeechstart/interim), springt der Badge sofort zurueck auf gruen.
  Auf dem Web-Speech-Pfad loest haeufig das Ende der Erkennungssitzung (onend) das Sprechende aus;
  in dem Fall wird nicht sofort versendet, sondern zunaechst die gelbe Pause vor der Antwort
  eingeschaltet und das Transkript erst nach Ablauf der konfigurierten Stille an die API uebergeben
  (wonach "Transcribing…" blau leuchtet) — sonst wuerde die gelbe Pause uebersprungen und gruen
  direkt auf blau wechseln. Wichtig: Der "User speaking"-Badge bleibt auch waehrend der Gelb-Pause
  (Sprechen beendet, Transkript wartet) beleuchtet — das "leuchten"-Kriterium umfasst neben dem
  aktiven Sprechen/VAD auch den Wartezustand (speechPause/Upload). Wuerde es nur an Sprechen/VAD
  haengen, fiele der Badge sobald das Sprechen endet auf grau zurueck und die gelbe Pause waere
  nie sichtbar.
- Der Settings-Dialog zeigt (nur lesend) den aktiven KI-Chat-Provider, das Modell und die API-Art
  (Chat-Completions vs. Responses) an. Die Auswahl selbst erfolgt serverseitig (siehe naechster Abschnitt).

## KI-Chat-Provider (OpenAI / Anthropic)
- Der Chat-Provider ist serverseitig waehlbar: `openai` (Standard) oder `anthropic`
  (Anthropics OpenAI-kompatibler Chat-Completions-Endpunkt, Basis-URL `https://api.anthropic.com`).
- Einstellung ueber Umgebungsvariablen (`CHAT_PROVIDER`, `ANTHROPIC_API_KEY`, `ANTHROPIC_BASE_URL`,
  `ANTHROPIC_CHAT_MODEL`, `ANTHROPIC_REASONING_EFFORT`) oder in `minichatgpt.conf`:
  `[general] provider = anthropic` und `[anthropic] api_key = ...`, `base_url`, `chat_model`, `reasoning_effort`.
  Der API-Key stammt aus der Konfiguration (Umgebung oder `minichatgpt.conf`), nie aus dem Browser.
- Haupt-Chat, Dokumenten-Zusammenfassung und Advisor-Analyse nutzen den gewaehlten Provider;
  Embeddings, Sprache (STT/TTS) und Web-Suche bleiben immer auf OpenAI (der Anthropic-Endpunkt kann nur Chat).
- Anthropic zwingt auf den Chat-Completions-Endpunkt (nie Responses API, da dieser OpenAI-exklusiv ist).
- Im Einstellungs-Dialog kann pro Browser ein Chat-Provider-Uebersteuerung gewaehlt werden
  (Auto/Server-Standard, OpenAI oder Anthropic). Sie wird im localStorage gespeichert und mit jedem
  Chat-Request gesendet; der API-Key stammt weiterhin nur aus der Server-Konfiguration
  (minichatgpt.conf / Umgebung), nie aus dem Browser. Die Uebersteuerung gilt nur fuer den Haupt-Chat;
  Dokumenten-Zusammenfassung und Advisor-Analyse nutzen weiterhin den Server-Standard.
- Pro Konversation kann rechts im Advisor-Balken ein Chat-Provider gewaehlt werden
  (Default = globale Einstellung, OpenAI oder Anthropic). Die Auswahl wird auf der Konversation gespeichert
  und hat Vorrang vor der globalen Browser-Uebersteuerung; sie gilt nur fuer den Haupt-Chat.

## Eingabelaengen
- Die textbasierten Eingabefelder sind auf die serverseitigen Groessenbegrenzungen begrenzt (via `maxlength`):
  - Canvas (Markdown): bis zu 200.000 Zeichen
  - Projekt-Beschreibung: bis zu 2.000 Zeichen
  - Projekt-Notizen: bis zu 4.000 Zeichen
  - Projekt-System-Prompt: bis zu 10.000 Zeichen
  - Speech-System-Prompt: bis zu 4.000 Zeichen

## Hinweis zur Weiterentwicklung
Die App ist modular aufgebaut (Projekte, Chats, Dokumente, Sprache).
Neue Ideen koennen pro Modul getestet werden, ohne den Rest stark zu beeinflussen.
