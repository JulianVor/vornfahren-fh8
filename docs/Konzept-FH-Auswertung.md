# Konzept: Auswertung für Family Historian 8

Stand 24.12.2026. **Stufe 1 bis 4 sind umgesetzt**, alles Weitere ist offen.

## Grundsatz

Family Historian 8 (FH) hat die Datenhoheit. Diese Anwendung liest und wertet aus; sie schreibt **nie** in den FH-Projektordner.
Gepflegt und korrigiert wird in FH. Die eigene Datenbank ist ein Spiegel, der jederzeit neu aufgebaut werden kann.

## Woher die Daten kommen

Das FH-Projekt ist eine GEDCOM-5.5.1-Datei in UTF-8:

`Dokumente\Family Historian Projects\<Projekt>\<Projekt>.fh_data\<Projekt>.ged`

Diese Datei wird als Ganzes übernommen, auf zwei Wegen (siehe Stufe 2). Sichtbar ist immer der in FH gespeicherte Stand.

* Die FH-Hilfe beschreibt diese Datei nicht als Schnittstelle. Ein Versionswechsel von FH kann etwas ändern.
* Geprüft mit FH 8.0.6: Der vorhandene Import liest die Datei ohne Fehler. Nicht übernommen werden vor allem die Orts- und Adressdatensätze `_PLAC` und `_ADDR`.
* Der „AI Connector“ von FH8 ist keine Grundlage: FH muss laufen, und jede Sitzung wird von Hand gestartet.

## Stufen

### 1. Abspaltung (umgesetzt)

Eigener Ordner ohne persönliche Daten, eigene Datenbank und eigene Ports, damit beide Programme nebeneinander laufen:

| | Vornfahren | Vornfahren FH |
|---|---|---|
| Oberfläche | 4200 | 4210 |
| Backend | 8080 | 8090 |
| Datenbank | 5432, `vornfahren` | 5434, `vornfahren_fh8` |

### 2. Synchronisieren (umgesetzt)

Ausgelöst wird immer von Hand; es gibt keine Überwachung im Hintergrund.

* **Plugin in FH** (`fh-plugin/Vornfahren FH synchronisieren.fh_lua`): nutzt die offizielle Plugin-Schnittstelle, um das
  Speichern zu verlangen (`fhInitialise … "save_required"`) und die Projektdatei zu finden (`CI_GEDCOM_FILE`), und schickt sie an
  die beim ersten Mal erfragte Adresse, angemeldet mit seinem Schlüssel (siehe Serverplan, Schritt 3). Es ändert nichts am Projekt. Von außen lässt sich ein FH-Plugin nicht starten.
* **Knopf „Synchronisieren“** in der Oberfläche: liest dieselbe Datei selbst, FH muss dafür nicht laufen.
* Die Datensätze werden nicht einzeln über die Lua-Funktionen ausgelesen: Die Datei enthält dieselben Daten, und der
  vorhandene Import ist dafür getestet.
* Der Stammbaum wird in einer Transaktion neu aufgebaut; schlägt das fehl, bleibt der bisherige Stand. Eine Datei ohne
  Schlusszeile `0 TRLR` wird abgewiesen, eine unveränderte nicht neu eingelesen.
* Erhalten bleiben: Personen-Kennungen (aus der FH-Datensatznummer), Ausgangsperson, Orte mit GOV-Zuordnung und Prüfstand
  (am Ortstext), Nachnamen-Entscheidungen. Koordinaten kommen allein aus der Datei.
* FH vergibt gelöschte Nummern nicht neu; umnummerieren sollte man nicht.

### 3. GOV übernehmen (umgesetzt)

Das GOV bleibt (Entscheidung vom 24.12.2026), aber nur für die historische Zugehörigkeit („damals gehörte der Ort zu …“).
Koordinaten kommen allein aus FH, auch beim Zuordnen neuer Orte.

* Unter „Orte zuordnen“ bietet ein Hinweis die einmalige Übernahme aus der bisherigen Anwendung an. Deren Datenbank muss
  laufen und wird nur gelesen (schreibgeschützte Verbindung, `vornfahren.takeover.*`).
* Kopiert werden Kennungen, historische Namen und Zugehörigkeiten samt übergeordneten Orten, der Prüfstand und der
  GOV-Zwischenspeicher. Der GOV wird dabei nicht abgefragt.
* Orte werden am Ortstext wiedererkannt. Was in der neuen Anwendung schon entschieden ist, bleibt; widersprechen sich alte
  Zuordnungen, wird keine übernommen.
* **Karten:** Für Orte, die in FH keine Koordinaten haben, zeigen die Karten
  ersatzweise die Position aus dem GOV (Entscheidung vom 24.12.2026, Sicht `place_positions`). Gespeichert wird sie nicht
  am Ort; sobald in FH Koordinaten stehen, gelten diese. Familienlandkarte und Personenkarte kennzeichnen die Ersatzlage.

### 4. Abspecken (umgesetzt)

Entfallen: Personen, Familien, Ereignisse, Quellen, Medien und Orte bearbeiten; GEDCOM-Import von Hand und Export; „Zuletzt bearbeitet“;
Stammbäume von Hand anlegen. Geblieben: Herkunft, Karten, Stammbaum, Verwandtschaft, Nachnamen, Listen, „Orte zuordnen“ samt
„Mit GOV abgleichen“, Stammbaum umbenennen und löschen, Wurzelperson.

* Die Schreibzugriffe gibt es im Programm nicht mehr (Test `ReadOnlyApiIT`). Die Dienste dahinter bestehen weiter; aufgerufen werden sie nur
  noch vom Synchronisieren und von Testhilfen.
* Den Bilderordner (Einstellungen) gibt es weiter, sonst wären gar keine Bilder sichtbar. Er liest einen Ordner auf dem Rechner, auf dem das
  Programm läuft, und **muss vor dem Serverbetrieb weg** bzw. durch das Hochladen über das Plugin ersetzt werden.

### 5. Auswerten

Eine Seite „Zum Prüfen“ mit FH-Datensatznummer, damit sich Fehler in FH beheben lassen: auffällige Sprünge, Ortstexte ohne
Koordinaten, Ortstexte mit widersprüchlichen Koordinaten.

## Betrieb auf einem Server (geplant)

Die Anwendung soll im Netz laufen, zunächst nur für die eigene Familie, aber so gebaut, dass auch andere FH-Nutzer sie nutzen könnten.

1. Bearbeiten-Funktionen entfernen (umgesetzt, siehe 4).
2. (umgesetzt) Anmeldung, Bereiche (einer je FH-Projekt) und Einladungen. Rollen: **Eigentümer** (alles ansehen, synchronisieren, Plugin verbinden,
   Orte zuordnen, einladen) und **Familienmitglied** (nur ansehen und auswerten). Einladung per Link, den der Eigentümer selbst verschickt;
   keine offene Registrierung. Jeder Zugriff prüft die Zugehörigkeit zum Bereich. GOV-Daten sind gemeinsam.
   Ein Bereich ist ein Stammbaum. Die Prüfung sitzt an einer Stelle (`account/AccessCheck`): Sie sieht jede Kennung, die ein
   Endpunkt erhält; ohne weitere Angabe liest ein Mitglied und ändert nur der Eigentümer. Familienmitglieder sehen alle Daten,
   auch die lebender Personen.
3. (umgesetzt) Plugin mit „Verbinden“ und HTTPS: Beim ersten Mal fragt es die Serveradresse und öffnet den Browser; nach „Erlauben“
   erhält es einen Schlüssel, der nur hochladen darf und widerrufen werden kann. Ohne Schlüssel wird nichts angenommen, auch nicht vom
   selben Rechner. Offene Anfragen gelten 10 Minuten und stehen nur im Speicher; gespeichert wird nur die Prüfsumme des Schlüssels.
   Die Datei geht als Base64 über `WinHttp`. Das Plugin ist mit dem Lua aus FH und nachgestellten FH-Funktionen und Dialogen geprüft,
   noch nicht in FH selbst.
4. (gebaut, noch nicht auf dem Server eingerichtet) Serverbetrieb und Umzug der Daten (samt GOV-Zuordnungen): Paket in `server/`,
   Anleitung in `docs/Serverbetrieb.md`. Lokal mit einer Datenkopie geprüft, auch mit HTTPS (selbst ausgestelltes Zertifikat).
5. Bilder und Dokumente. Später eventuell Vorschläge zurück nach FH, nur über das Plugin und nur nach Bestätigung.

Solange der Server nicht eingerichtet ist, läuft alles auf dem eigenen Rechner.

## Offen

* Medien: wo die verknüpften Dateien liegen und ob die Pfade in FH stimmen, ist noch nicht geprüft. Ein hier verknüpfter
  Medienordner geht beim Synchronisieren bisher verloren.
* Adressen (`_ADDR`) und Markierungen (`_FLGS`) aus FH auswerten.
