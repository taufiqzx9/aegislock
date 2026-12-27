@echo off
title AegisLock Anti-Theft Platform
echo Starting AegisLock Real-Time Command Center...
start "" "http://127.0.0.1:8765"
"C:\Users\dpopu\.gemini\antigravity\scratch\py\python.exe" "%~dp0server\app.py"
pause
