# Vornfahren FH auf einem eigenen Server

Ein Linux-Server mit Docker und SSH-Zugang genügt (geprüft wurde das Paket auf Docker Desktop, gedacht ist es für Ubuntu 24.04).
Die Befehle „auf Ihrem Rechner“ laufen in PowerShell im Projektordner, `IP` steht für die Adresse des Servers.

## Was läuft dort

| Dienst | Aufgabe |
| --- | --- |
| `vornfahren-web` | Caddy: liefert die Oberfläche aus, reicht `/api` weiter, besorgt mit Domain selbst das HTTPS-Zertifikat. Nur er ist erreichbar. |
| `app` | das Backend |
| `db` | PostgreSQL, nur intern |
| `backup` | sichert die Datenbank täglich nach `server/sicherungen/` (14 Tage) |

## 1. Vorbereiten

Falls gewünscht, **vorher auf Ihrem Rechner** unter „Orte zuordnen“ die GOV-Zuordnungen aus der bisherigen Anwendung übernehmen;
auf dem Server geht das nicht mehr.

## 2. Anwendung auf den Server bringen

Der Code kommt über GitHub auf den Server. Einmalig dort:

```bash
git clone https://github.com/JulianVor/vornfahren-fh8.git /opt/vornfahren
cd /opt/vornfahren/server && sh einrichten.sh
```

Beim ersten Mal entsteht `/opt/vornfahren/server/.env` mit zufälligen Geheimnissen; das Bauen dauert einige Minuten. `.env` und
die Sicherungen gehören nicht ins Repository. Ohne Domain ist die Anwendung nur auf dem Server selbst erreichbar.

## 3. Daten umziehen

Auf Ihrem Rechner (die lokale Datenbank muss laufen):

```powershell
powershell -ExecutionPolicy Bypass -File .\server\daten-exportieren.ps1
```

```powershell
scp .\data\umzug.dump root@IP:/root/umzug.dump
```

Auf dem Server:

```bash
cd /opt/vornfahren/server && sh wiederherstellen.sh /root/umzug.dump && rm /root/umzug.dump
```

Mit umgezogen werden Stammbaum, GOV-Zuordnungen, Nachnamen-Entscheidungen und Ihr Konto (gleiche E-Mail-Adresse, gleiches
Passwort). Anmeldungen und Plugin-Verbindungen nicht: Die richten Sie auf dem Server einmal neu ein. Bilddateien fehlen.

## 4. Testen ohne Domain (SSH-Tunnel)

Auf Ihrem Rechner, das Fenster offen lassen:

```powershell
ssh -L 8480:127.0.0.1:8480 root@IP
```

Dann im Browser `http://localhost:8480` öffnen und anmelden. Das FH-Plugin fragt nach einer neuen Adresse, sobald die alte nicht
erreichbar ist: die lokale Anwendung also beenden, `http://localhost:8480` eingeben und im Browser erlauben.

## 5. Domain einrichten

1. Beim Anbieter der Domain einen A-Eintrag (und für IPv6 einen AAAA-Eintrag) auf den Server setzen. Eine Subdomain genügt.
2. **A – Auf dem Server läuft schon ein Webserver** auf 80 und 443 (zum Beispiel Caddy eines anderen Projekts): In
   `/opt/vornfahren/server/.env` die Zeilen `COMPOSE_FILE` und `PROXY_NETWORK` aktivieren; als Netzwerk das des vorhandenen
   Webservers eintragen (`docker network ls`). Dessen Konfiguration bekommt einen Eintrag, bei Caddy:

   ```text
   ahnen.example.de {
       reverse_proxy vornfahren-web:80
   }
   ```

   **B – Die Ports sind frei:** in `.env` die vier Zeilen am Ende aktivieren und die Domain eintragen.
3. `cd /opt/vornfahren/server && sh einrichten.sh`, bei A danach den vorhandenen Webserver neu laden.

Danach läuft alles unter `https://ihre-domain`; im Plugin geben Sie diese Adresse ein, und

## Betrieb

* **Aktualisieren:** Änderungen auf Ihrem Rechner committen und pushen (`git push`), dann auf dem Server
  `sh /opt/vornfahren/server/aktualisieren.sh`.
  Daten und `.env` bleiben.
* **Sicherungen** liegen auf demselben Server; holen Sie gelegentlich eine zu sich:
  `scp "root@IP:/opt/vornfahren/server/sicherungen/*.dump" .\data\`
* **Sofort sichern:** `docker compose exec backup sh /sichern.sh` (im Ordner `server`).
* **Zurückholen:** `sh wiederherstellen.sh sicherungen/DATEI.dump`; danach das Plugin neu verbinden.
* **Passwort vergessen:** in `.env` die Zeile `RECOVERY=true` aktivieren, `sh einrichten.sh`, auf der Anmeldeseite „Passwort neu
  setzen“ wählen (der Einrichtungscode steht in `.env`), Zeile wieder entfernen, `sh einrichten.sh`. Das geht mit jeder
  vorhandenen E-Mail-Adresse, also auch für andere Nutzer.
  **Tragen Sie dabei einen neuen `SETUP_CODE` ein:** Den bisherigen kennen alle, die sich damit registriert haben, und
  solange `RECOVERY` aktiv ist, könnte jede dieser Personen jedes Passwort neu setzen.
* **Protokoll ansehen:** `docker compose logs app`
* **Bilder und Dokumente** liegen im Docker-Speicher `appdata`, jede Datei nur einmal. Die Sicherung erfasst sie
  **nicht**: Die Originale liegen in Family Historian, nach einem Verlust sendet das Plugin sie erneut. Der Server nimmt
  keine Dateien mehr an, wenn weniger als 5 GB frei sind (`MIN_FREE_SPACE`), und höchstens 10 GB je Konto
  (`FILES_PER_ACCOUNT`), beides in `.env` änderbar.

## Weitere Nutzer

Jeder registriert sich selbst: Adresse der Anwendung öffnen, „Neues Konto anlegen“, dazu der Einrichtungscode. Den geben Sie
weiter; er steht auf dem Server in `.env`:

```bash
grep SETUP_CODE .env      # im Ordner server
```

Wer den Code kennt, kann sich registrieren. Soll das nicht mehr gehen, tragen Sie in `.env` einen neuen ein und führen
`sh einrichten.sh` aus; vorhandene Konten bleiben. Jeder lädt nach dem Anmelden das Plugin herunter und verbindet es.

Stammbäume werden nicht geteilt: Jeder sieht nur die eigenen. Die Daten aller Nutzer liegen auf Ihrem Server: Sie sind dafür
verantwortlich, sie sichern sie mit, und die Nutzer sollten wissen, dass Sie als Betreiber technisch darauf zugreifen
können. Konten löschen Sie unter „Einstellungen → Nutzer“ (sichtbar nur für das Konto aus der Ersteinrichtung).

## Server absichern

Das gehört nicht zur Anwendung, lohnt sich aber: Anmeldung per SSH-Schlüssel statt Passwort, Aktualisierungen einspielen und nach
„System restart required“ neu starten.
