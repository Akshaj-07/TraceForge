@echo off
cd /d "%~dp0"
java -jar TraceForge.jar
if errorlevel 1 pause
