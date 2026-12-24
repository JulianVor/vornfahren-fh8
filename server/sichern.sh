#!/bin/sh
# Sichert die Datenbank; laeuft im Dienst "backup", jederzeit auch von Hand:
#   docker compose exec backup sh /sichern.sh
set -e
umask 077
file=/sicherungen/vornfahren-$(date +%F_%H%M%S).dump
pg_dump -h db -U vornfahren -d vornfahren_fh8 -Fc -f "$file.neu"
mv "$file.neu" "$file"
find /sicherungen -name 'vornfahren-*.dump' -mtime +14 -delete
echo "Gesichert: $file"
