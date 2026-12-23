@echo off
setlocal
cd /d "%~dp0"
chcp 65001 >nul
set "PYTHONUTF8=1"
set "PYTHONIOENCODING=utf-8"

set "PY_EXE=%LOGLENS_PYTHON%"
if defined PY_EXE if exist "%PY_EXE%" goto :run
set "PY_EXE=D:\LogLens-Python-Runtime-Build\python.exe"
if exist "%PY_EXE%" goto :run

for /f "delims=" %%i in ('where python 2^>nul') do (
    set "PY_EXE=%%i"
    goto :run
)

echo [ERROR] Python 3 not found. Please install Python 3 or set LOGLENS_PYTHON.
if "%~1"=="" pause
exit /b 1

:run
"%PY_EXE%" -u "tools\build_all.py" %*
set "RC=%ERRORLEVEL%"
echo.
if "%RC%"=="0" (
    echo [SUCCESS] Build finished! Artifacts are in dist\
) else (
    echo [FAILED] Build failed with exit code %RC%.
)
if "%~1"=="" pause
exit /b %RC%
