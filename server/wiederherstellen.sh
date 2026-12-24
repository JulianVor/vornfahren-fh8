#!/bin/sh
# Ersetzt die Datenbank auf dem Server durch eine Sicherung oder durch den Export vom eigenen Rechner.
#   ./wiederherstellen.sh pfad/zur/datei.dump
set -e
[ -f "$1" ] || { echo "Aufruf: $0 datei.dump"; exit 1; }
file=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
cd "$(dirname "$0")"

# </dev/null: sonst verschluckt docker die Antwort auf die Rueckfrage
docker compose up -d db </dev/null
until docker compose exec -T db pg_isready -q -h 127.0.0.1 -U vornfahren -d vornfahren_fh8 </dev/null; do sleep 1; done
printf 'Die Daten auf diesem Server werden ersetzt. Weiter? (ja/nein) '
read -r answer
[ "$answer" = ja ] || { echo Abgebrochen.; exit 1; }

docker compose stop app backup vornfahren-web </dev/null >/dev/null
# vorher sichern, was da ist
if ! docker compose run --rm -T --entrypoint sh backup /sichern.sh </dev/null; then
  docker compose up -d </dev/null
  echo "Die Sicherung des bisherigen Stands ist fehlgeschlagen; es wurde nichts ersetzt."
  exit 1
fi
trap 'echo "Fehlgeschlagen. Der bisherige Stand liegt in $(pwd)/sicherungen und laesst sich mit diesem Skript zurueckholen."' EXIT
docker compose exec -T db dropdb -U vornfahren --if-exists --force vornfahren_fh8 </dev/null
docker compose exec -T db createdb -U vornfahren vornfahren_fh8 </dev/null
docker compose exec -T db pg_restore -U vornfahren -d vornfahren_fh8 --no-owner --exit-on-error < "$file"
# Verbindungen und Anmeldeschluessel gehoerten zum alten Ort: Plugin und Browser melden sich neu an
docker compose exec -T db psql -q -U vornfahren -d vornfahren_fh8 -v ON_ERROR_STOP=1 \
  -c "DELETE FROM plugin_keys; DELETE FROM app_secrets;"
docker compose up -d </dev/null
trap - EXIT
echo "Wiederhergestellt."
