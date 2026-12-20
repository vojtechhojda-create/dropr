@echo off
cd /d "%~dp0"
if not exist node_modules (
  echo Instaluji zavislosti...
  call npm install
)
call npm start
echo.
echo Aplikace skoncila. Pokud je nahore chyba, poslete mi ji.
pause
