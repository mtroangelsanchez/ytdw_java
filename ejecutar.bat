@echo off
set JAVA_HOME=C:\D\Desarrollo\Software\Java\jdk-21.0.11
set PATH=%JAVA_HOME%\bin;%PATH%

if not exist "target\youtube-downloader-2.0.0.jar" (
    echo JAR no encontrado. Ejecuta primero: compilar.bat
    pause
    exit /b 1
)

java -jar target\youtube-downloader-2.0.0.jar %*
