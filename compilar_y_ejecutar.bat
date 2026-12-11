@echo off
echo ============================================
echo   YouTube Playlist Downloader v2.0
echo   Maven Build + Run
echo ============================================
echo.

set JAVA_HOME=C:\D\Desarrollo\Software\Java\jdk-21.0.11
set PATH=%JAVA_HOME%\bin;%PATH%

if not exist "tools" mkdir tools
if not exist "config" mkdir config

echo Compilando con Maven...
call mvn clean package -q -DskipTests

if %ERRORLEVEL% NEQ 0 (
    echo.
    echo ERROR: La compilacion fallo.
    pause
    exit /b 1
)

echo Compilacion exitosa! Iniciando...
echo.

java -jar target\youtube-downloader-2.0.0.jar
