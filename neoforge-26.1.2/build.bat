@echo off
chcp 65001 > nul
setlocal
rem Author: dishanhai
rem Use the caller's JDK 25 installation (JAVA_HOME or PATH).
set "BUILD_EXIT=1"

powershell.exe -NoProfile -File "%~dp0..\build-status.ps1" -Kind TEST -Message "Running NeoForge 26.1.2 build checks."
call "%~dp0..\neoforge-1.21.1\gradlew.bat" -p "%~dp0." build --no-daemon
set "BUILD_EXIT=%ERRORLEVEL%"
if not "%BUILD_EXIT%"=="0" goto finish
echo NeoForge 26.1.2 產物：
dir /b "%~dp0build\libs\*.jar"

:finish
echo.
if "%BUILD_EXIT%"=="0" (
    powershell.exe -NoProfile -File "%~dp0..\build-status.ps1" -Kind OK -Message "Build and JAR verification completed."
) else (
    powershell.exe -NoProfile -File "%~dp0..\build-status.ps1" -Kind FAIL -Message "Build exited with code %BUILD_EXIT%. See the details above."
)
if /i not "%~1"=="--no-pause" pause
exit /b %BUILD_EXIT%
