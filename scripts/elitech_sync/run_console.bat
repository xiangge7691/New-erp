@echo off
rem Elitech temperature/humidity import console
rem Start local web page: token update, day scan, per-record import.
chcp 65001 >nul
set PYTHONIOENCODING=utf-8
cd /d "%~dp0"
python th_console.py %*
if errorlevel 1 pause
