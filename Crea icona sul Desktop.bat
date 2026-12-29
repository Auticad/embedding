@echo off
rem Da eseguire una volta: crea sul Desktop l'icona che avvia tutto.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\crea-icona.ps1"
if errorlevel 1 pause & exit /b 1
timeout /t 5 >nul
