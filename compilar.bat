@echo off
echo ============================================
echo   Compilando YouTube Playlist Downloader v2.0
echo ============================================
echo.

set JAVA_HOME=C:\D\Desarrollo\Software\Java\jdk-21.0.11
set PATH=%JAVA_HOME%\bin;%PATH%

if not exist "tools" mkdir tools
if not exist "config" mkdir config

echo Compilando con Maven...
call mvn clean package -DskipTests

if %ERRORLEVEL% NEQ 0 (
    echo.
    echo ERROR: La compilacion fallo.
    pause
    exit /b 1
)

echo.
echo Compilacion exitosa!
echo JAR generado en: target\youtube-downloader-2.0.0.jar
echo.
echo Para ejecutar GUI:  ejecutar.bat
echo Para ejecutar CLI:  java -jar target\youtube-downloader-2.0.0.jar --help
pause
