# Vornfahren FH – Auswertung für Family Historian 8

> **Abspaltung von „Vornfahren“.** Family Historian 8 ist führend, diese Anwendung wertet nur aus. Personen, Familien, Ereignisse, Quellen,
> Medien und Orte werden hier **nicht bearbeitet**: Gepflegt wird in Family Historian, danach wird synchronisiert. Plan: `docs/Konzept-FH-Auswertung.md`.

## Anmeldung und Nutzer

Beim ersten Öffnen legen Sie Ihr Konto an (Name, E-Mail-Adresse, Passwort mit mindestens 10 Zeichen). Ihm gehören die
vorhandenen Stammbäume. Die E-Mail-Adresse ist nur der Anmeldename; die Anwendung verschickt keine E-Mails.

**Stammbäume werden nicht geteilt.** Jeder Nutzer hat sein eigenes Family Historian und sein eigenes Konto, synchronisiert
seine eigenen Stammbäume und sieht nur diese.

**Weitere Nutzer** registrieren sich selbst: auf der Anmeldeseite „Neues Konto anlegen“. Von einem anderen Rechner aus
brauchen sie dafür den **Einrichtungscode** (`SETUP_CODE`, derselbe wie bei der ersten Einrichtung); am Rechner selbst wird
er nicht verlangt. Wer den Code kennt, kann beliebig viele Konten anlegen. Nach fünf falschen Versuchen ist für diese
Adresse eine Viertelstunde Pause. Wer den Server betreibt, hat technisch Zugriff auf die Datenbank. Das erste Konto sieht
unter „Einstellungen → Nutzer“ alle Konten und kann sie samt ihren Stammbäumen löschen. Das Plugin gibt es zum
Herunterladen unter „Einstellungen → Family-Historian-Plugin“.

Angemeldet bleibt man 30 Tage, auch über Neustarts hinweg. **Passwort vergessen:** Anwendung mit der Umgebungsvariablen
`RECOVERY=true` starten, auf der Anmeldeseite „Passwort neu setzen“ wählen, danach wieder ohne die Variable starten.

Was auf Dateien dieses Rechners zugreift (Synchronisieren aus der Anwendung, Bilderordner, GOV-Übernahme), geht **nur**
vom selben Rechner aus. Für den Betrieb auf einem Server wird das mit `LOCAL_ACCESS=false` abgeschaltet.
Das FH-Plugin meldet sich mit einem eigenen Schlüssel an und geht auch von einem anderen Rechner aus.

## Betrieb auf einem Server

Das Paket dafür liegt in `server/` (Docker, HTTPS über Caddy, tägliche Sicherung). Schritt für Schritt:
[docs/Serverbetrieb.md](docs/Serverbetrieb.md).

## Daten aus Family Historian holen

`starten.cmd` doppelklicken, dann einer der beiden Wege:

* **In Family Historian:** `Tools → Plugins`, „Vornfahren FH synchronisieren“ ausführen. Einmalig dafür installieren: Die Datei
  `fh-plugin\Vornfahren FH synchronisieren.fh_lua` nach `C:\ProgramData\Calico Pie\Family Historian 8\Plugins` kopieren.
  Das Plugin verlangt, ungespeicherte Änderungen zu speichern, und liest sonst nur. Während des Sendens zeigt es in drei
  Schritten, wie weit es ist. Danach bietet es an, die verknüpften Bilder und Dokumente zu senden, die auf dem Server
  noch fehlen (abbrechbar; beim nächsten Mal geht es mit dem Rest weiter). Die Personenseite zeigt alles, was zu einer
  Person gehört – auch was an Ereignissen, an der Ehe oder an Quellenangaben hängt: Bilder als Vorschau mit Großansicht,
  PDF und Text zum Öffnen im Browser, übrige Dokumente zum Herunterladen.

  **Beim ersten Mal verbinden:** Das Plugin fragt nach der Adresse, unter der Sie die Anwendung im Browser öffnen
  (`http://localhost:4210`), und öffnet dort den Browser. Anmelden, den Code vergleichen, „Erlauben“ klicken, dann in FH auf
  „OK“. Danach sendet es ohne Rückfrage. Sein Schlüssel darf nur Projektdaten senden; „Einstellungen →
  Family-Historian-Plugin → Trennen“ macht ihn ungültig. Er liegt je Windows-Benutzer in den Plugin-Daten von FH.
  Zu einem anderen Rechner sendet das Plugin nur verschlüsselt (`https://`).
* **In der Anwendung:** oben auf „Synchronisieren“. Beim ersten Mal wird nach der Datei
  `…\<Projekt>.fh_data\<Projekt>.ged` gefragt. Gelesen wird der in FH gespeicherte Stand.

Das erste Einlesen dauert bei rund 2000 Personen etwa eine Dreiviertelminute.

### GOV-Zuordnungen aus der bisherigen Anwendung übernehmen

Einmalig nach dem ersten Synchronisieren: die Datenbank der bisherigen Anwendung starten (dort `starten.cmd`), hier
„Orte zuordnen“ öffnen und auf „Übernehmen“ klicken. Die alte Datenbank wird nur gelesen. Koordinaten kommen aus
Family Historian; fehlen sie, zeigen die Karten ersatzweise die Position des zugeordneten GOV-Orts.

## Überblick

Lokal ausführbare Webanwendung zur Auswertung von Ahnenforschung: Stammbaum grafisch erkunden, Verwandtschaft, Nachnamen und Karten
auswerten und – das Besondere – **Orte historisch korrekt** darstellen
(„Neugraben 1854“ gehörte zum Königreich Hannover, nicht zu Hamburg; erst seit 1. April 1937 ist es Hamburg).

* **Backend:** Java 21, Spring Boot 4.1, Spring Data JPA/Hibernate, PostgreSQL, Flyway, OpenAPI (springdoc) – modularer Monolith
* **Frontend:** Angular 22 (Signals), Angular Material, d3 (Zoom/Layout) – deutsche Oberfläche, responsive
* **Betrieb:** vollständig lokal, keine Cloud, keine kostenpflichtigen oder zwingend erforderlichen externen Dienste

## Inhalt

1. [Schnellstart](#schnellstart)
2. [Voraussetzungen](#voraussetzungen)
3. [Konfiguration](#konfiguration)
4. [Funktionen](#funktionen)
5. [Historische Ortsverwaltung](#historische-ortsverwaltung)
6. [GOV-Anbindung](#gov-anbindung)
7. [GEDCOM beim Synchronisieren](#gedcom-beim-synchronisieren)
8. [REST-API](#rest-api)
9. [Architektur und Datenmodell](#architektur-und-datenmodell)
10. [Tests](#tests)
11. [Projektstand und Grenzen](#projektstand-und-grenzen)

## Schnellstart

**Windows, zum täglichen Benutzen:** Docker Desktop starten und [`starten.cmd`](starten.cmd) doppelklicken. Die Datei startet Datenbank,
Backend und Oberfläche und öffnet den Browser. Backend und Oberfläche laufen in zwei minimierten Fenstern; zum Beenden diese Fenster
schließen. Läuft schon etwas, wird es weiterverwendet. Voraussetzung: Werkzeuge wie unten beschrieben und einmal `npm install` in
`frontend`.

Von Hand:

```powershell
# 1. Datenbank starten (PostgreSQL in Docker)
docker compose up -d

# 2. Backend starten (Port 8090) - optional mit fiktivem Beispielstammbaum
cd backend
$env:SAMPLE_DATA = "true"
.\mvnw.cmd spring-boot:run      # Linux/macOS: ./mvnw spring-boot:run  (oder mit installiertem Maven: mvn spring-boot:run)

# 3. Frontend starten (Port 4210, leitet /api an das Backend weiter)
cd ../frontend
npm install
npm start
```

Danach: <http://localhost:4210> (Oberfläche) · <http://localhost:8090/swagger-ui.html> (API-Dokumentation).

Ohne `SAMPLE_DATA` ist die Anwendung leer, bis zum ersten Mal synchronisiert wird.

## Voraussetzungen

| Werkzeug | Version | Zweck |
| --- | --- | --- |
| JDK | 21 | Backend |
| Maven | 3.9+ (oder `./mvnw`) | Backend-Build |
| Node.js | 20.19+ / 22.12+ / 24+ (getestet mit 26) | Frontend |
| Docker | aktuell | PostgreSQL und Integrationstests (Testcontainers) |

Windows: JDK/Node z. B. per `winget install EclipseAdoptium.Temurin.21.JDK OpenJS.NodeJS.LTS`.

## Konfiguration

Die Konfiguration liegt in `backend/src/main/resources/application.yml` und lässt sich über Umgebungsvariablen überschreiben
(Vorlage: [`.env.example`](.env.example)).

| Variable | Standard | Bedeutung |
| --- | --- | --- |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | `jdbc:postgresql://localhost:5434/vornfahren_fh8`, `vornfahren` | Datenbank |
| `SERVER_PORT` | `8090` | Port des Backends |
| `CORS_ORIGINS` | `http://localhost:4210` | erlaubte Browser-Herkunft (nur ohne Proxy nötig) |
| `LOCAL_ACCESS` | `true` | Anfragen vom selben Rechner dürfen Dateien dieses Rechners lesen |
| `SETUP_CODE` | leer | erlaubt die Ersteinrichtung auch von einem anderen Rechner aus |
| `RECOVERY` | `false` | erlaubt, ein vergessenes Passwort neu zu setzen |
| `IMPORT_DIR` | `./data/imports` | eingelesene GEDCOM-Dateien |
| `MEDIA_DIR` | `./data/media` | Fotos und Dokumente |
| `SAMPLE_DATA` | `false` | beim Start einen fiktiven Beispielstammbaum anlegen (nur wenn noch kein Stammbaum existiert) |
| `GOV_MODE` | `http` | GOV-Anbindung: `http` (Standard, mit Cache und Rückfall) oder `none` (rein lokal) |
| `GOV_CACHE_TTL_DAYS`, `GOV_TIMEOUT_SECONDS` | `30`, `10` | GOV-Cache und Zeitüberschreitung |

Das Datenbankschema wird ausschließlich von Flyway verwaltet (`backend/src/main/resources/db/migration`); Hibernate prüft es beim Start (`validate`).

### Hinweise zum Frontend-Build

* `npm start` (Entwicklungsserver) und `npm test` benötigen keine weitere Einrichtung. `npm run build` erzeugt das Produktionspaket unter `frontend/dist`.
* `package.json` pinnt über `overrides` die Bibliothek `rolldown` auf 1.2.19. Grund: Auf einem Rechner mit Windows-Anwendungssteuerung (Smart App Control/WDAC) wurde
  die native Datei von `rolldown` 1.3.1 blockiert („An Application Control policy has blocked this file“), und der Produktions-Build brach mit
  „Cannot find native binding“ ab. Wer diese Einschränkung nicht hat, kann den Eintrag entfernen. Die Richtlinie selbst wurde nicht angetastet.
* Das Backend lässt sich ohne installiertes Maven mit dem Wrapper (`mvnw`) bauen; der Wrapper lädt Maven 3.9.16 beim ersten Aufruf.

## Funktionen

* **Personen:** mehrere Namen und Namensvarianten (Geburts-, Ehename, …), Geschlecht, Ereignisse (Geburt, Taufe, Tod, Bestattung, Beruf, Wohnorte, …),
  Notizen, Fotos/Dokumente, Quellenangaben – so, wie sie in Family Historian erfasst sind.
* **Unscharfe Datumsangaben:** `12.03.1854`, `1854`, `um 1854`, `vor 1854`, `nach 1854`, `zwischen 1850 und 1860`, GEDCOM-Schreibweisen
  (`ABT`, `BEF`, `AFT`, `BET … AND …`, `FROM … TO …`), julianischer Kalender. Der **Originaltext bleibt immer erhalten**; zusätzlich wird ein
  Intervall für Sortierung und Suche berechnet. Unverständliche Texte bleiben als Text erhalten.
* **Familien:** Ehe, Scheidung, mehrere Ehen, Adoptiv-, Pflege-, Stiefkinder, unbekannter Elternteil.
* **Stammbaum:** Vorfahren-, Nachkommen- und Familienansicht (SVG), Zoomen/Verschieben, Karte mit Lebensdaten, Zweige ein-/ausklappen,
  Navigation zur Detailseite. Es werden nur die benötigten Verwandten
  generationsweise geladen; an der Ladegrenze lassen sich weitere Generationen nachladen.
* **Personenliste:** serverseitige Pagination und Sortierung; Suche in allen Namensvarianten, Vor-/Nachname, Geburts-/Sterbejahr (berücksichtigt
  unscharfe Daten), Geburts-/Sterbeort, Geschlecht.
* **Personendetail:** Stammdaten, Lebenslauf als Zeitachse (eigene Ereignisse, Heiraten, Kinder, Tod von Eltern/Partnern), Eltern, Partner, Kinder,
  Geschwister (voll/halb), Stiefeltern, Ereignisse, Orte, Notizen, Quellen, Fotos.
* **Mehrere Stammbäume:** alle Daten gehören genau einem Stammbaum; Stammbäume sind voneinander getrennt.
* **Verwandtschaft:** „Wie ist A mit B verwandt?“ – Blutsverwandtschaft über die nächsten gemeinsamen Vorfahren mit deutschen Bezeichnungen
  (auch Halb- und generationsversetzte Verwandtschaft, mehrere Linien), sonst über Adoption/Pflege, durch Heirat (Schwager, Schwieger-, Stief-)
  oder als kürzeste erfasste Verbindung. Fehlende Angaben werden benannt (z. B. „voll- oder halbblütig ist offen“).
* **Paten und Zeugen:** Geteilte Ereignisse aus Family Tree Maker (`_SHAR` mit `ROLE`) werden übernommen: Auf der Taufe stehen die Paten, auf
  ihrer Seite „Patin bei Taufe von …“. Die Verwandtschaftssuche nennt Verbindungen über Patenschaften **getrennt von Verwandtschaft** (direkt
  oder über das Patenkind). In der Nachnamen-Auswertung zählen Personen ohne Familie, die nur Paten sind, standardmäßig nicht mit (Schalter).
  Die GEDCOM-Standardform `ASSO`/`RELA` wird nur aufbewahrt, nicht angezeigt.
* **Seitenzweige im Stammbaum:** In der Vorfahrenansicht hat jede Person mit weiteren Kindern unten an der Karte einen Knopf `▾ Anzahl`.
  Die Kinder sind nie von sich aus aufgeklappt; sie stehen als Geschwister in der passenden Generation und lassen sich Stufe für Stufe weiter
  aufklappen (z. B. Vorfahr → Großonkel → dessen Sohn). Zuklappen schließt auch alles darunter. Geschwister, die über beide Elternteile
  erreichbar sind, erscheinen einmal.
* **Verwandtschaftsweg im Stammbaum:** „Im Stammbaum anzeigen“ auf der Verwandtschaftsseite öffnet den normalen Stammbaum, in dem
  anfangs genau entlang der Verbindung zwischen A und B aufgeklappt ist: wie gewohnt mit dem Elternpaar (der Weg ist hervorgehoben),
  alles Übrige ist zu. Eltern (`+`/`−` oben an der Karte) und Kinder (`▾ Anzahl` unten) lassen sich wie gewohnt auf- und zuklappen;
  „Nur den Weg“ stellt den Anfang wieder her. Unten am Stamm steht die Wurzelperson aus den Einstellungen, wenn sie A oder B ist, sonst B
  (in direkter Linie der Nachkomme). Führt ein zweiter Zweig vom gemeinsamen Vorfahren wieder abwärts, liegt er links, und auch dort
  stehen die Eltern als Paar; die zweiten Elternteile dieses Zweigs haben (wie Seitenzweige allgemein) keine Knöpfe für ihre eigenen
  Eltern. Bei Verbindungen durch Heirat steht ab jedem Partner (⚭) ein weiterer Baum daneben. Lange Wege beginnen in lesbarer Größe bei
  der Person unten; „Alles einpassen“ zeigt den ganzen Weg. Bei mehreren Linien lässt sich wechseln. Verbindungen allein über
  Patenschaften werden dort nicht dargestellt.
* **Wurzelperson:** je Stammbaum in den Einstellungen (oder auf der Personenseite) festlegbar. Die Stammbaumansicht beginnt dort,
  Personenseiten zeigen die Verwandtschaft zu ihr, und in der Verwandtschaftssuche ist sie als Person B vorausgewählt.
* **Nachnamen:** häufigste Geburtsnamen mit Schreibweisen, Personenzahl und Zeitraum (Ehenamen zählen nie). Zusammengezählt wird nur, was gleich
  klingt (Meyer/Meier), durch Eltern-Kind-Folge oder beide Schreibweisen bei einer Person belegt **und** ähnlich geschrieben ist
  (Lindfett → Lindfeld) oder was Sie selbst zusammenlegen. Nur ähnliche Namen werden vorgeschlagen; jede Gruppierung lässt sich trennen.
* **Lebensstationen (Karte je Person):** Auf der Personenseite zeigt eine Karte alle Ereignisse mit Ortsangabe (Geburt, Taufe, Wohnorte, Heirat, Tod,
  Bestattung, Beruf mit Ort …) als nummerierte Marker plus chronologische Liste. Beides ist synchronisiert (Klick auf Eintrag → Marker
  hervorgehoben und zentriert; Klick auf Marker → Eintrag hervorgehoben). Mehrere Ereignisse am selben Ort teilen sich einen Marker. Die
  gestrichelte Linie zeigt nur die **Reihenfolge bekannter Stationen**, keine belegte Reiseroute; Aufenthaltszeiträume dazwischen sind unbekannt.
  Das Popup nennt Ort, Ereignis, Datum, historische Bezeichnung/Zugehörigkeit **zum Ereigniszeitpunkt**, heutige Lage und Quelle. Der Schalter
  „Historisch / Heute“ (oben rechts) gilt für die ganze Anwendung. Ereignisse ohne Koordinaten bleiben in der Liste (Symbol „kein Marker“),
  ungenaue Daten (`um 1850`) und widersprüchliche Angaben (zwei abweichende Geburten) werden gekennzeichnet; ohne Datum gibt es keine historische Zuordnung.
* **Familienlandkarte:** Navigationspunkt „Familienlandkarte“ – alle Ereignisse des Stammbaums an Orten mit Koordinaten, je Ort ein Marker (mit
  Clustering). Filter (kombinierbar, serverseitig): Personenbezug (Gesamter Stammbaum, Vorfahren, Nachkommen, einzelne Person), Ereignisarten
  (Geburten, Taufen, Heiraten, Wohnorte, Sterbefälle, Bestattungen), Zeitraum (Jahr von/bis, Schnellwahl 1800–1850 …; Ereignisse ohne Datum
  entfallen dann). Es wird nur der sichtbare Kartenausschnitt geladen. Das Popup zeigt heutige Lage, historische Bezeichnungen, Zahl der Ereignisse und
  Personen sowie Links zu den Personenseiten.
  *Voraussetzung für Marker:* Der Ort braucht Koordinaten (aus Family Historian, ersatzweise die Position des zugeordneten GOV-Orts). Koordinaten werden nie aus übergeordneten
  Orten geschätzt. **Kartenkacheln** kommen von OpenStreetMap (`tile.openstreetmap.org`, dafür ist Internet nötig; ohne Verbindung bleiben die Marker
  nutzbar). Einen eigenen oder lokalen Kachelserver trägt man im Browser unter `localStorage['vornfahren.tileUrl']` ein, z. B. `http://localhost:8081/{z}/{x}/{y}.png`.
* **Herkunft der Familienzweige:** Navigationspunkt „Herkunft“ – wo lebten die Vorfahren, und zu welcher Linie gehören sie? Ausgehend von
  einer wählbaren Person (Standard: Wurzelperson; die Wahl merkt sich der Browser) beginnen die Zweige bei den Eltern, **Großeltern** oder
  Urgroßeltern. Je Vorfahr wird **ein** Ort gezeigt: der erste mit Koordinaten aus Geburt, Taufe, Wohnort, Heirat, Tod, Bestattung; steht
  ein aussagekräftigerer Ort ohne Koordinaten davor, wird das als „Ersatzort“ vermerkt. Jeder Ort ist ein Ring in den Farben der dort
  vertretenen Zweige mit der Zahl der Personen; wer auf mehreren Wegen Vorfahr ist, gehört zu mehreren Zweigen. Die Personen zwischen
  Ausgangsperson und Zweigbeginn verbinden Zweige und werden nicht eingefärbt. Zweige lassen sich ein- und ausschalten („nur“), der
  Zeitraum filtert nach Geburtsjahr (ersatzweise Jahr des gezeigten Ereignisses). Ein Klick auf einen Ort listet die Personen mit ihrer **Verwandtschaft** zur gewählten
  Person („Urgroßmutter“; wer auf mehreren Wegen Vorfahr ist, wird nach dem kürzesten benannt; ebenso im Zeitband). Zu Beginn
  zeigt die Karte das Kerngebiet (95 % der Personen), **Alle Orte zeigen** holt auch ferne Orte ins Bild. Darunter steht, wer **nicht** auf
  der Karte ist und an welchen Orten Koordinaten fehlen. Gibt es leibliche Eltern, folgen die Linien nur diesen.
  **Wege:** Gebogene Pfeile führen vom Ort eines Elternteils zum Ort des Kindes, ab 5, **20**, 50 oder 100 km, gefärbt nach dem Zweig des
  Elternteils (grau, wo mehrere Zweige gemeinsam zur Ausgangsperson weitergehen), dicker bei mehreren gleichen Schritten. Durchgezogen
  nur, wenn beide Orte aus Geburt oder Taufe stammen, sonst gestrichelt (abschaltbar). Ein Pfeil ist **keine Reiseroute**; über eine
  Generation ohne Ort wird nie hinweg verbunden. Gezählt wird, was nicht gezeichnet ist. Ein Klick auf einen Pfeil nennt Eltern und Kind
  samt Herkunft der Orte. Der **Zeitraffer** spielt in 25-Jahres-Schritten ab, wer bis dahin geboren war (ein Weg zählt zum Geburtsjahr
  des Kindes; Wege älter als 50 Jahre verblassen); er beginnt dort, wo nennenswert Daten einsetzen, und lässt sich anhalten und von Hand
  verstellen.
  **Steckbrief** (ohne Karte, über alle Zeiten): zuerst, **wo die Zweige zusammenkamen**, also die Elternpaare zwischen Zweigbeginn und
  Ausgangsperson mit erfasster Heirat (sonst wird das gemeinsame Kind genannt) sowie Vorfahren, die zu mehreren Zweigen gehören. Je Zweig
  der früheste belegte Ort (auch ohne Koordinaten), die **Heimatgegenden je Jahrhundert** (Orte bis 15 km zusammengefasst und nach dem
  Ort mit den meisten Personen benannt) und die drei weitesten Wechsel von Elternteil zu Kind. **Zum Prüfen** werden zwei Arten
  auffälliger Sprünge genannt, ohne etwas zu ändern: (a) Geburt und Taufe, Tod und Bestattung oder Einträge vom selben Tag, die ab 50 km
  auseinander liegen; fehlen Koordinaten, nur wenn der Ortstext („Ort, Kreis, Bundesland, Staat“) verschiedene Bundesländer nennt, die
  Entfernung bleibt dann unbekannt (das trifft auch Nachbarorte beiderseits einer Landesgrenze). (b) „Weit weg und wieder zurück“:
  Eltern und Kind höchstens 30 km auseinander, die Person dazwischen mindestens 60 km von beiden.
  **Zeitband:** je Zweig eine Zeile, je Jahrhundert ein Feld mit den häufigsten Gegenden; ein Klick listet die Personen.
  Ein- und ausgeschaltete Zweige gelten in allen drei Darstellungen.

## Historische Ortsverwaltung

Ein Ort ist nicht einfach ein Text mit aktueller Zugehörigkeit. Das Datenmodell trennt:

| Konzept | Tabelle / Entität | Inhalt |
| --- | --- | --- |
| Geografische Identität | `places` / `Place` (*HistoricalPlace*) | Ortstyp, Koordinaten, Herkunft |
| Historische Namen | `place_names` / `PlaceName` | mehrsprachig, mit Gültigkeitszeitraum |
| Politische/administrative Zugehörigkeit | `place_affiliations` / `PlaceAffiliation` | übergeordneter Ort + Art + Zeitraum |
| Verwaltungshierarchie | rekursiv über die Zugehörigkeiten | Kette Ort → Kreis/Provinz → Staat |
| Ortsgeschichte | `place_histories` / `PlaceHistory` | Eingemeindung, Umbenennung, Gebietsübergang … |
| Kennungen | `place_external_identifiers` | z. B. GOV-ID |
| Belege | `place_sources` | Quelle, URL, Lizenz/Attribution |
| Ortstypen | `place_types` / `PlaceType` | Staat, Provinz, Kreis, Gemeinde, … |
| Originaltext | `events.place_original` | GEDCOM-/Eingabetext, geht nie verloren |

**Unscharfe Zeiträume:** Beginn und Ende sind jeweils ein Intervall (`FuzzyPeriod`: „1866“ = irgendwann 1866). Die Auflösung unterscheidet
*sicher* gültig, *möglich* (Datum liegt im Unsicherheitsbereich) und *nicht gültig*. Mehrere gleichzeitig sichere Zugehörigkeiten gleicher Art
werden als **Widerspruch** gemeldet.

**Nichts wird erfunden:** Für die historische Ansicht zählen nur *datierte* Angaben. Orte aus GEDCOM-Texten („Neugraben, Harburg, Hamburg, Deutschland“)
werden mit der genannten Hierarchie als *undatiert und ungeprüft* übernommen – sie erscheinen in der heutigen Ansicht, nie als historische Zugehörigkeit.
Ohne belegte Daten zeigt die historische Ansicht nur den Ortsnamen und den Hinweis „historisch nicht belegt“.

**Anzeigearten** (Umschalter in der Kopfzeile): *Historisch* – „Neugraben, Königreich Hannover“ (zum Datum des Ereignisses) und *Heute* –
„Neugraben, Hamburg, Deutschland“.

**Beispieldaten:** Der fiktive Beispielstammbaum (nur beim Start mit `SAMPLE_DATA=true`) enthält Neugraben mit
Königreich Hannover (1814–1866), Provinz Hannover/Preußen (1866–1937) und Hamburg (seit 1. April 1937, Gesetz über Groß-Hamburg).
Diese Ortsdaten sind **vereinfachte Beispieldaten** und im Datensatz entsprechend gekennzeichnet; vor eigener Verwendung bitte anhand der angegebenen Quellen prüfen.

## GOV-Anbindung

Das Modul `gov` (Paket `de.vornfahren.gov`) bindet das [Geschichtliche Ortsverzeichnis](https://gov.genealogy.net/) über einen Adapter an:

* `GovGateway` – Schnittstelle (Suche, Objektabruf) mit eigenem Modell (Namen, Typen, Beziehungen mit Zeiträumen)
* `GovCache` – lokaler Cache in PostgreSQL (`gov_objects`, `gov_object_names`, `gov_object_types`, `gov_object_relations`, `gov_search_cache`),
  frischer Cache → Gateway → veralteter Cache als Rückfall
* `GovImportService` – übernimmt Objekt samt historischen Namen und Verwaltungszugehörigkeiten (inkl. übergeordneter Objekte) als lokale Orte,
  speichert die GOV-ID als externe Kennung sowie Quelle und Attribution
* datumsbezogene Abfragen direkt auf GOV-Daten: `GET /api/gov/objects/{govId}/historical-context?date=`
* Fehlerbehandlung: ist GOV nicht erreichbar, melden Suchen „GOV nicht erreichbar“ und liefern lokale Orte/Cache weiter; direkte Abrufe antworten
  mit `503` und verständlicher Meldung. **Die Anwendung funktioniert vollständig ohne GOV** (`GOV_MODE=none` oder GOV nicht erreichbar).

**HTTP-Adapter (`GovHttpGateway`):** nutzt ausschließlich Abfragen aus der OpenAPI-Spezifikation des GOV, vor allem `GET /api/searchByNameAndType?placename=` und `GET /api/getObject?itemId=`
(dazu `searchRelatedByName`, `searchByBoundingBox`, `position` sowie für die Kartenflächen `searchDescendantsByType`, das wegen seiner Dauer die vierfache Zeitgrenze hat).
Zuordnung der Antwort: `name` (mit Sprache und Zeitraum) → historische Namen, `type` → Ortstyp (Abbildung der 284 Typen der offiziellen GOV-Typenliste auf die lokalen Ortstypen, Rest „Sonstiges“),
`partOf` mit Zeitraum → Verwaltungszugehörigkeit, `position` → Koordinaten. Zeitangaben des GOV (Julianische Tageszahl + `precision`) werden nie genauer übernommen als geliefert
(Jahresangabe bleibt Jahr, nur Tagesangaben werden tagesgenau). Beziehungen ohne Zeitangabe bleiben *undatiert* und zählen nie als historischer Beleg.
Ein-/Ausschalten: `GOV_MODE=http` (Standard) bzw. `GOV_MODE=none`. Bei Zeitüberschreitung, Serverfehler oder einer Nicht-JSON-Antwort (z. B. Schutzseite) gilt GOV als nicht erreichbar.
Der erste Aufruf einer Ortssuche kann einige Sekunden dauern (die Zugehörigkeitsketten werden Objekt für Objekt abgerufen), danach liefert der lokale Cache.

> **Lizenz/Attribution – bitte selbst prüfen:** Die OpenAPI-Spezifikation nennt keine Lizenz. Laut GenWiki steht das „Mini-GOV“ unter CC BY-ND 4.0; für den vollständigen Datenbestand habe ich keine
> Lizenzangabe gefunden (laut Verein für Computergenealogie „Linked Open Data“). Die Anwendung speichert an jedem übernommenen Datensatz Herkunft, GOV-ID, Link und einen Attributionstext
> (`vornfahren.gov.attribution`) und zeigt ihn an. Bitte die Bedingungen beim Verein klären, bevor Sie GOV-Daten weitergeben oder veröffentlichen.

## GEDCOM beim Synchronisieren

Es gibt keinen Import von Hand und keinen Export. Die folgende Technik liest die Projektdatei von Family Historian ein.

* **Parser:** eigener, speicherschonender Streaming-Parser (`Gedcom551Parser`) hinter der Schnittstelle `GedcomParser`.
  *Bibliotheksprüfung:* gedcom4j (Maven Central: letzte Version 4.0.1, Stand 2016) ist nicht gepflegt, auf Java 8 ausgelegt, kennt kein GEDCOM 7 und lädt die ganze
  Datei in den Speicher – das erfüllt die Anforderungen (Streaming, Erhalt unbekannter Tags, Zeilenmeldungen) nicht. GEDCOM ist zeilenbasiert und einfach genug
  für eine eigene Implementierung. GEDCOM 7.0 ist über die Schnittstelle vorbereitet; 7.0-Dateien werden mit Hinweis best-effort gelesen.
* **Zeichensätze:** UTF-8 (mit/ohne BOM), UTF-16, ANSI/Windows-1252, IBM-PC, ANSEL (inkl. fälschlich als ANSEL deklariertem UTF-8).
* **Alles oder nichts:** Die Übernahme erfolgt in einer Transaktion. Unbekannte/nicht abgebildete Tags werden als Rohtext aufbewahrt;
  Originaldatum, Originalort und GEDCOM-Kennungen bleiben erhalten.
* **Bilder und Dokumente:** Die Datei enthält nur die Pfade der Medien; sie werden als Einträge **ohne Datei** angelegt. Unter
  **Einstellungen → Bilder und Dokumente** geben Sie den Ordner an, in dem die Dateien liegen. Zugeordnet wird über den **Dateinamen**
  (Groß-/Kleinschreibung egal, Unterordner werden durchsucht); die Originale werden nie verändert. Nach dem Synchronisieren muss die
  Zuordnung wiederholt werden.

## REST-API

Interaktive Dokumentation: `http://localhost:8090/swagger-ui.html` (OpenAPI: `/v3/api-docs`). Fehler folgen RFC 9457 (`application/problem+json`, deutsche Meldungen).

Alles außer Ersteinrichtung, Registrieren, Anmelden und dem Verbinden des Plugins verlangt eine Anmeldung (Sitzungs-Cookie; schreibend zusätzlich das
CSRF-Token aus dem Cookie `XSRF-TOKEN` im Kopf `X-XSRF-TOKEN`). Jede Kennung in einer Anfrage wird gegen die Zugehörigkeit zum
Stammbaum geprüft; fremde Einträge sehen aus wie nicht vorhandene (404).

| Bereich | Endpunkte (Auswahl) |
| --- | --- |
| Anmeldung | `GET /api/auth/status`, `POST /api/auth/setup\|register\|login\|logout\|password` |
| Nutzer (erstes Konto) | `GET /api/users`, `DELETE /api/users/{accountId}` |
| Synchronisieren | `POST /api/fh/sync` und `GET /api/fh/sync/progress`, `GET`/`PUT /api/fh/files` für Bilder und Dokumente (nur mit Plugin-Schlüssel: `Authorization: Bearer …`), `POST /api/fh/sync-file`, `GET /api/fh/mirrors` |
| Plugin verbinden | `POST /api/fh/connect[/key]` (ohne Anmeldung), `GET /api/fh/connect/{code}`, `POST …/approve`, `GET /api/fh/keys`, `DELETE /api/fh/keys/{id}` |
| Personen | `GET /api/persons`, `GET /api/persons/{id}`, `GET /api/persons/{id}/relatives`, `GET /api/persons/{id}/events` |
| Stammbaum | `GET /api/trees/{id}/ancestors\|descendants\|family?personId=`, `GET /api/trees/{id}/selection?persons=` |
| Orte | `GET /api/places/search?treeId=&q=&date=`, `GET /api/places/{id}`, `GET /api/places/{id}/historical-context?date=1854-06-12` |
| Verwandtschaft, Namen | `GET /api/persons/{id}/associations`, `GET /api/trees/{id}/relationship?from=&to=`, `PUT /api/trees/{id}/root-person`, `GET /api/trees/{id}/surnames`, `POST/DELETE /api/trees/{id}/surnames/decisions` |
| Karte | `GET /api/persons/{id}/life-journey` (Lebensstationen mit historischem/heutigem Ortskontext), `GET /api/trees/{id}/map/events?scope=ALL\|PERSON\|ANCESTORS\|DESCENDANTS&personId=&fromYear=&toYear=&eventTypes=BIRT,DEAT&bbox=minLon,minLat,maxLon,maxLat`, `GET /api/trees/{id}/map/branches?rootId=&depth=2\|4\|8` (Familienzweige) |
| GOV | `GET /api/gov/status\|search`, `GET /api/gov/objects/{govId}[/historical-context]` |
| Quellen, Medien | `GET /api/sources`, `GET /api/media/{id}/file`, `POST /api/media/link-folder`, `GET /api/persons/{id}/media` |

Schreibend sind nur Synchronisieren, die GOV-Zuordnung, Nachnamen-Entscheidungen, Stammbaum umbenennen/löschen, Wurzelperson, der Bilderordner
sowie Anmeldung, Zugang und Plugin-Verbindungen.
Der Test `ReadOnlyApiIT` hält diese Liste fest. Die früheren Schreibzugriffe gibt es nur noch im Testcode (`*TestEndpoints`), um Testdaten anzulegen.

JPA-Entitäten werden nie direkt ausgeliefert, nur DTOs.

## Architektur und Datenmodell

Modularer Monolith (ein Maven-Modul, Paket je Fachbereich unter `backend/src/main/java/de/vornfahren`):

```
common   Datums- und Zeitraumlogik (GenealogicalDate, FuzzyPeriod), Fehlerbehandlung
tree     Stammbäume, Stammbaum-Graph (Vorfahren/Nachkommen)
person   Personen, Namen, Suche, Zeitachse
family   Familien, Mitglieder, Beziehungen, Verwandtschaft
event    Ereignisse (Person/Familie)
place    historische Ortsverwaltung (Modell, Auflösung, Suche)
gov      GOV-Port, Cache, Import
gedcom   Parser, Mapper, Übernahme
fh       Synchronisieren, GOV-Übernahme
account  Konten, Anmeldung, Registrierung, Zugriffsprüfung, Plugin-Schlüssel
source   Quellen, Zitate        media   Fotos, Dokumente        demo   Beispielstammbaum
```

Datenbank (Flyway-Migrationen `V1`–`V14`, UUIDs als Schlüssel, Fremdschlüssel und Indizes, Trigram-Indizes für die Suche): `trees`, `persons`, `person_names`,
`families`, `family_members` (Rolle PARTNER/CHILD, Beziehungsart BIRTH/ADOPTED/STEP/FOSTER/…), `events`, `places`, `place_names`, `place_affiliations`,
`place_histories`, `place_external_identifiers`, `place_sources`, `place_types`, `sources`, `citations`, `media`, `media_links`, `gedcom_imports`, `import_warnings`,
`gedcom_raw_records`, `fh_files`, `gov_*` (Cache), `accounts`, `tree_owners`, `app_secrets`, `plugin_keys`. Eltern-Kind-Beziehungen hängen am Familienmitglied, nicht an der Person (kein `father_id`/`mother_id`).

Entwurfsentscheidungen:

* `persons` enthält eine **abgeleitete Lese-Zusammenfassung** (Anzeigename, Geburt/Tod für Liste/Suche/Sortierung); Quelle der Wahrheit bleiben Namen und Ereignisse.
* Entitäten referenzieren sich über UUID-Spalten, nicht über Hibernate-Assoziationen (einfache Aggregate, kein Lazy-Loading-Ärger); der Import schreibt daher in
  Abhängigkeitsphasen.
* Vorbereitet, aber **nicht** implementiert: Duplikaterkennung, Vergleich von GEDCOM-Dateien, Plausibilitätsprüfung von Lebensdaten, KI-Quellenanalyse, historische Karten,
  Migrationen auf Karten, Forschungsaufgaben, gemeinsame Bearbeitung. Ins Netz gehört die Anwendung nur mit dem
  Paket aus `server/` (HTTPS, keine Sonderrechte für Anfragen vom selben Rechner), nicht mit `starten.cmd`.

## Tests

```powershell
cd backend
mvn test                     # Unit- und Integrationstests (Docker muss laufen: Testcontainers startet PostgreSQL)
cd ../frontend
npm test                     # Vitest
```

Abgedeckt: Datumsintervalle und Zeitraumlogik, Personenverwaltung und Suche, Familienbeziehungen (Mehrfachehen, Adoption, Stief-/Halbgeschwister, Zyklen),
Stammbaum-Graph, GEDCOM-Parser (Zeichensätze, CONC/CONT, Fehlerfälle), GEDCOM-Import/Export inkl. Vorschau, Duplikaterkennung, Importfehler und Roundtrip über mehrere
Generationen, historische Ortszuordnung (Neugraben 1854), mehrdeutige Orte, Widersprüche, GOV-Anbindung (Mock, Cache, Ausfall).

Optional, mit eigener Datei (keine Personendaten in der Ausgabe):

```powershell
mvn test -Dtest=RealFileSmokeIT "-DargLine=-Dvornfahren.realGedcom=C:\pfad\datei.ged"
```

## Projektstand und Grenzen

* GOV: Abbildung der Typen und Zeiträume beruht auf der Spezifikation und der offiziellen Typenliste; Besonderheiten einzelner GOV-Objekte (z. B. mehrere gleichzeitige Verwaltungszugehörigkeiten) werden als „möglich“ bzw. Widerspruch gekennzeichnet, nicht aufgelöst.
* GEDCOM 7.0: nur best-effort-Lesen mit Hinweis.
* Das Frontend wird im Entwicklungsbetrieb mit `ng serve` und Proxy betrieben; ein fertiges Paket (Frontend im Backend ausliefern) ist nicht Teil des MVP.

## GOV: Orte zuordnen (Arbeitsliste)

**Grundregel: Im Zweifel wird nichts zugeordnet.** Der Ort gilt dann als mehrdeutig, und Sie entscheiden.

### Zuordnungsregeln

Automatisch zugeordnet wird nur, wenn genau ein GOV-Objekt in Frage kommt:

- Gibt es konkrete übergeordnete Orte (Kreis, Land …), müssen **alle** in der heutigen GOV-Kette vorkommen (ganze Namen). Dabei gilt:
  „Hannöver“ ist nicht „Hannover“; Objekte, die laut GOV Teil voneinander sind (Siedlungspunkt und Stadt, Altstadt und Stadt), sind **ein** Ort;
  neben einer Stadt oder Gemeinde zählen gleichnamige Verwaltungsebenen und Verzeichniseinträge nicht (ein bloßes Dorf verdrängt aber keinen
  Landkreis). Bleiben zwei verschiedene Orte übrig, ist der Name mehrdeutig.
- **Stadtstaat:** Nennen Ihre Angaben den Ort selbst noch einmal als übergeordneten Ort („Berlin, Berlin, Germany“), ist er der Ort im
  gleichnamigen Bundesland – sofern es heute genau ein solches im genannten Staat gibt. Liegt darin eine eigene gleichnamige Stadt (Bremen),
  ist sie gemeint, sonst das Land selbst (Berlin). Führt das GOV daneben ein weiteres „X in X“, das nicht dazugehört (Hamburg), bleibt der
  Ort mehrdeutig.
- Die Namenssuche des GOV bricht nach 500 Treffern ab (Berlin fehlt darin). Dann werden Länder, Städte und Gemeinden dieses Namens
  zusätzlich gezielt gesucht.
- Die Namenssuche des GOV ist auch sonst unvollständig (mancher Stadtteil fehlt darin). Passt keiner ihrer Treffer, dienen Objekte unterhalb des
  übergeordneten Orts (auch Kirchen) als Wegweiser, und der Ort wird in deren Umgebung über den Kartenausschnitt gesucht.
- Als Kandidaten werden nur Objekte angeboten, die zu Ihren Angaben passen – sofern es welche gibt.
- „Heutige GOV-Kette“: Gelten mehrere Zugehörigkeiten gleichzeitig, gehen Verwaltungs- und Ortsebenen (Gemeinde, Amt, Kreis, Land …) vor
  Einträgen vom Typ „Sonstiges“. Sonst verdrängt etwa ein Standesamtsbezirk, den das GOV seit 1876 ohne Enddatum führt, die heutige
  Gemeinde, und die Kette endet in einem längst aufgelösten Staat (Grüntal → „Mecklenburg-Schwerin“). Das gilt auch für die Anzeige. Führt
  das GOV mehrere echte Ebenen ohne Zeitangabe nebeneinander, bleibt offen, welche davon die Kette zeigt.
- Staaten und Überstaatliches („Deutschland“, „Bundesrepublik Deutschland“, „Europäische Union“ …) sind nie ein Beleg.
- Es zählen nur Ihre **eigenen** Angaben (GEDCOM, manuell), nichts, was erst aus dem GOV dazukam.
- Ohne konkreten übergeordneten Ort: nur wenn es überhaupt nur ein Objekt dieses Namens gibt und es ein Staat, Land oder eine Provinz ist.
- Lassen sich nicht alle gleichnamigen Objekte prüfen (über 150 Suchtreffer), wird nie automatisch zugeordnet.
- Kirchen- und Gerichtsobjekte werden nie automatisch zugeordnet.

Bekannte Grenze: Die Lage (Entfernung zur angegebenen Region) wird noch nicht geprüft.

### Seite „Orte zuordnen“

- Reiter **Mehrdeutig, Nicht gefunden, Ungeprüft, Zur Kontrolle, Zurückgestellt, Erledigt**, sortiert nach Zahl der Ereignisse, mit Fortschrittsanzeige.
- Je Ort: Ihre Originalangaben, Kandidaten mit Zugehörigkeit und Karte, Suche unter anderem Namen. Es ist **nie ein Kandidat vorausgewählt**.
- **Karte:** Dörfer und Ortsteile sind Punkte, Kreise, Bezirke und Gemeinden **Flächen** (Umriss der Orte, die laut GOV heute oder früher
  dazugehörten – keine amtlichen Grenzen). Kennt das GOV nur, wozu ein Kandidat gehört, zeigt die Karte dieses Gebiet **gestrichelt**
  und nennt dessen Art, statt einen scheinbar genauen Punkt zu setzen (`GET /api/gov/objects/{govId}/extent`, ändert nichts). Aus der
  weiten Übersicht zoomt die Auswahl eines Kandidaten heran, **Alle zeigen** führt zurück. Flächen erscheinen nach wenigen Sekunden.
- Entscheidungen: **Übernehmen, Ohne GOV, Kein Ort, Später**; bei Verknüpfungen **Passt** oder **Falsch – lösen**. Jede Entscheidung wird gespeichert,
  nie erneut gefragt und lässt sich einmal zurücknehmen. Tastatur: `1`–`9`, `Enter`, `O`, `K`, `S`.
- **Neue Orte prüfen** bearbeitet nur ungeprüfte Orte mit Ereignissen (ca. 1–5 s pro Ort). Im Menü: „Offene mit neuen Regeln erneut prüfen“, „Nicht gefundene erneut suchen“,
  „Verknüpfungen nachprüfen“ (ändert nichts, markiert unsichere), „Unsichere Zuordnungen lösen“ (sie werden mehrdeutig) und „Nicht bestätigte
  Zuordnungen zurücksetzen“. Von Ihnen Bestätigtes bleibt dabei erhalten.
- Verknüpfungen aus früheren Versionen stehen einmalig unter „Zur Kontrolle“.

### Anreichern, Ortsliste, Schnittstellen

- Eine Zuordnung ergänzt Namen, Zugehörigkeiten, Typ und Position **additiv** (nichts wird überschrieben). Kirchliche und gerichtliche übergeordnete
  Objekte werden als solche eingeordnet. Auf der Ortsseite geht dasselbe über „Mit GOV abgleichen“.
- Die dabei angelegten Verwaltungsebenen („GOV-Hilfsorte“, ohne eigene Ereignisse) sind in Ortsliste und Vorschlägen ausgeblendet; die Ortsliste
  hat dafür den Schalter „GOV-Verwaltungsebenen anzeigen“ und ist nach Nutzung sortiert.
- Endpunkte: `/api/gov/review` (Liste, `/summary`, `/{placeId}/candidates`, `/{placeId}/decision`, `/unlink-flagged`), `POST /api/gov/bulk`
  (`mode`: `NEW`, `RETRY_NOT_FOUND`, `RECHECK_OPEN`, `AUDIT`), `POST /api/gov/reclassify`, `POST /api/gov/unlink`, `GET /api/places/overview`.
- Der Lizenzstatus der GOV-Daten ist nicht abschließend geklärt; die Quellenangabe wird mitgeführt.
