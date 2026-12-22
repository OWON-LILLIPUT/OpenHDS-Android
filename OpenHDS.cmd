@echo off
setlocal
cd /d "%~dp0"
if errorlevel 1 exit /b 1
if not defined ANDROID_HOME set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
set "PYTHONPATH=%~dp0pc\.python-deps;%PYTHONPATH%"
call gradlew.bat :pc:stage
if errorlevel 1 exit /b 1
set "OPENHDS_JAVAW=javaw.exe"
if defined JAVA_HOME set "OPENHDS_JAVAW=%JAVA_HOME%\bin\javaw.exe"
start "" "%OPENHDS_JAVAW%" -cp "pc\build\lib\*" local.openhds.mobile.DesktopKt %*
