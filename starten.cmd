@echo off
rem Startet Vornfahren FH unabhaengig von anderen Programmen: Datenbank, Backend und Oberflaeche.
rem Backend und Oberflaeche laufen in zwei eigenen (minimierten) Fenstern. Zum Beenden diese Fenster schliessen.
rem VORNFAHREN_OHNE_BROWSER=1 oeffnet keinen Browser und wartet nicht auf Tastendruck.
chcp 65001 >nul
setlocal
title Vornfahren FH starten
cd /d "%~dp0"

echo Vornfahren FH wird gestartet ...
echo.

docker info >nul 2>&1
if errorlevel 1 (
    echo Docker Desktop läuft nicht. Bitte Docker Desktop öffnen, warten, bis es bereit ist,
    echo und diese Datei dann noch einmal starten.
    goto fehler
)

echo [1/3] Datenbank ...
docker compose up -d --wait
if errorlevel 1 goto fehler

echo [2/3] Backend und Oberfläche ...
call :antwortet http://localhost:8090/api/auth/status
if not errorlevel 1 (
    echo       Das Backend läuft bereits.
    goto oberflaeche
)
call :belegt 8090
if not errorlevel 1 (
    echo Port 8090 ist von einem anderen Programm belegt. Bitte dieses beenden und neu starten.
    goto fehler
)
start "Vornfahren FH Backend - zum Beenden schliessen" /min cmd /k "backend\mvnw.cmd -B -f backend\pom.xml spring-boot:run"

:oberflaeche
call :antwortet http://localhost:4210/
if not errorlevel 1 (
    echo       Die Oberfläche läuft bereits.
    goto bereit
)
call :belegt 4210
if not errorlevel 1 (
    echo Port 4210 ist von einem anderen Programm belegt. Bitte dieses beenden und neu starten.
    goto fehler
)
start "Vornfahren FH Oberflaeche - zum Beenden schliessen" /min cmd /k "npm --prefix frontend start -- --port 4210"

:bereit
echo [3/3] Warten, bis alles bereit ist. Das kann ein bis zwei Minuten dauern ...
call :warten http://localhost:4210/api/auth/status
if errorlevel 1 (
    echo Die Anwendung antwortet nicht. Die Meldungen stehen in den beiden minimierten Fenstern.
    goto fehler
)
echo.
echo Fertig: http://localhost:4210
echo Zum Beenden die beiden minimierten Fenster "Vornfahren FH ..." schließen.
if defined VORNFAHREN_OHNE_BROWSER exit /b 0
start "" http://localhost:4210
ping -n 9 127.0.0.1 >nul
exit /b 0

:fehler
echo.
if not defined VORNFAHREN_OHNE_BROWSER pause
exit /b 1

:antwortet
powershell -NoProfile -Command "try { Invoke-WebRequest -UseBasicParsing -TimeoutSec 5 '%~1' | Out-Null; exit 0 } catch { exit 1 }"
exit /b %errorlevel%

:belegt
powershell -NoProfile -Command "if (Get-NetTCPConnection -State Listen -LocalPort %~1 -ErrorAction SilentlyContinue) { exit 0 } else { exit 1 }"
exit /b %errorlevel%

:warten
powershell -NoProfile -Command "$bis = (Get-Date).AddMinutes(4); while ((Get-Date) -lt $bis) { try { Invoke-WebRequest -UseBasicParsing -TimeoutSec 5 '%~1' | Out-Null; exit 0 } catch { Start-Sleep -Seconds 2 } }; exit 1"
exit /b %errorlevel%
