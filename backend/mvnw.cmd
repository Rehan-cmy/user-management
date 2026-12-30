@REM Maven Wrapper startup script for Windows
@REM Downloads Apache Maven on first run, then runs it. No global Maven install needed.
@echo off
setlocal

set MVNW_DIR=%~dp0
set MVNW_REPOURL=https://repo.maven.apache.org/maven2
set MVNW_VERSION=3.9.9
set MVNW_HOME=%USERPROFILE%\.m2\wrapper\dists\apache-maven-%MVNW_VERSION%-bin

if not exist "%MVNW_HOME%\bin\mvn.cmd" (
  echo Downloading Apache Maven %MVNW_VERSION%...
  powershell -NoProfile -ExecutionPolicy Bypass -Command ^
    "$d='%MVNW_HOME%'; New-Item -ItemType Directory -Force -Path $d | Out-Null; " ^
    "$t=Join-Path $env:TEMP 'maven.zip'; " ^
    "Invoke-WebRequest -Uri '%MVNW_REPOURL%/org/apache/maven/apache-maven/%MVNW_VERSION%/apache-maven-%MVNW_VERSION%-bin.zip' -OutFile $t; " ^
    "Expand-Archive -Path $t -DestinationPath (Split-Path $d) -Force; " ^
    "Remove-Item $t -Force"
  if not exist "%MVNW_HOME%\bin\mvn.cmd" (
    echo Failed to install Maven. Install it manually and retry.
    exit /b 1
  )
)

call "%MVNW_HOME%\bin\mvn.cmd" %*