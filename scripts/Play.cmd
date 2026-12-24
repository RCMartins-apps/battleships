@echo off
setlocal
cd /d "%~dp0"
if not exist "runtime\bin\java.exe" goto incomplete
if not exist "dist\index.html" goto incomplete
if not exist "lib\*.jar" goto incomplete
set "BATTLESHIPS_WEB=%CD%\dist"
set "BATTLESHIPS_PUZZLES=%LOCALAPPDATA%\Battleships\puzzles"
set "BATTLESHIPS_LOCAL=1"
set "BATTLESHIPS_PORT=5183"
set "BATTLESHIPS_ORIGIN=http://127.0.0.1:5183"
echo Starting Battleships. Keep this window open while playing.
echo Close this window to stop the game.
"runtime\bin\java.exe" -cp "lib\*" pt.rmartins.battleships.server.Main
if not errorlevel 1 exit /b 0
echo Could not start. Check whether Battleships is already running on port 5183.
goto failed
:incomplete
echo Extract the entire Battleships Windows ZIP before running Play.cmd.
:failed
if not defined BATTLESHIPS_NO_BROWSER pause
exit /b 1
