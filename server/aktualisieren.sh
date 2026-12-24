#!/bin/sh
# Holt den neuen Stand aus Git und startet ihn. Daten, .env und Sicherungen bleiben.
set -e
cd "$(dirname "$0")"
git pull --ff-only
exec sh einrichten.sh
