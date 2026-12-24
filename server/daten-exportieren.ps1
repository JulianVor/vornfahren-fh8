# Auf Ihrem Rechner ausfuehren: sichert die lokale Datenbank in eine Datei fuer den Server.
# Die Datei enthaelt Ihre Familiendaten und das Konto (Passwort nur als Pruefsumme).
$ErrorActionPreference = 'Stop'
$ordner = Join-Path $PSScriptRoot '..\data'
New-Item -ItemType Directory -Force $ordner | Out-Null
$datei = Join-Path (Resolve-Path $ordner) 'umzug.dump'
# Umweg ueber eine Datei im Container: PowerShell wuerde die Bytes sonst veraendern
docker exec vornfahren-fh8-db pg_dump -U vornfahren -d vornfahren_fh8 -Fc -f /tmp/umzug.dump
if ($LASTEXITCODE -ne 0) { throw 'Die lokale Datenbank ist nicht erreichbar. Laeuft Docker? (starten.cmd)' }
docker cp vornfahren-fh8-db:/tmp/umzug.dump $datei
if ($LASTEXITCODE -ne 0) { throw 'Die Datei konnte nicht kopiert werden.' }
docker exec vornfahren-fh8-db rm /tmp/umzug.dump
Write-Host "Fertig: $datei"
