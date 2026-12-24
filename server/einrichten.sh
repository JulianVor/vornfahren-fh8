#!/bin/sh
# Erster Start und jede Aktualisierung auf dem Server: legt fehlende Geheimnisse an, baut und startet alles.
set -e
cd "$(dirname "$0")"
umask 077
if [ ! -f .env ]; then
  secret() { head -c 24 /dev/urandom | base64 | tr '+/' '-_'; }
  sed -e "s|^DB_PASSWORD=$|DB_PASSWORD=$(secret)|" -e "s|^SETUP_CODE=$|SETUP_CODE=$(secret)|" env.example > .env
  echo "Datei .env mit zufaelligen Geheimnissen angelegt."
fi
mkdir -p sicherungen
chmod 700 sicherungen
docker compose up -d --build
docker compose ps
