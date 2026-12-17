@echo off
rem Run against the active native local PostgreSQL and Ollama stack.
pushd "%~dp0"
".runtime\training-venv\Scripts\python.exe" scripts\evaluate_release.py
set "evaluation_exit=%ERRORLEVEL%"
popd
exit /b %evaluation_exit%
