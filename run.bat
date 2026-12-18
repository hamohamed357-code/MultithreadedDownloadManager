@echo off
setlocal
set "JAR_PATH=%~dp0target\multithreaded-download-manager-1.0.0.jar"

if not exist "%JAR_PATH%" (
    echo Executable JAR not found at "%JAR_PATH%".
    echo Please build first with: mvn clean package
    pause
    exit /b 1
)

set "JAVA_EXE="
if exist "C:\Program Files\Java\jdk-22\bin\javaw.exe" set "JAVA_EXE=C:\Program Files\Java\jdk-22\bin\javaw.exe"
if not defined JAVA_EXE if exist "%USERPROFILE%\.jdks\openjdk-21.0.1\bin\javaw.exe" set "JAVA_EXE=%USERPROFILE%\.jdks\openjdk-21.0.1\bin\javaw.exe"
if not defined JAVA_EXE if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javaw.exe" set "JAVA_EXE=%JAVA_HOME%\bin\javaw.exe"
if not defined JAVA_EXE set "JAVA_EXE=javaw"

start "" "%JAVA_EXE%" -jar "%JAR_PATH%"
endlocal
