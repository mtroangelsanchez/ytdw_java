@echo off
setlocal
REM ============================================================
REM  Empaqueta YouTube Downloader como app-image Windows (sin JDK)
REM  Salida: %OUT%\YouTubeDownloader\ , %OUT%\YouTubeDownloader.zip
REM  y, si WiX esta instalado, %OUT%\YouTubeDownloader-2.0.0.exe
REM ============================================================
cd /d "%~dp0"
set APP=YouTubeDownloader
set VER=2.0.0
REM Carpeta de salida (por defecto dist2; o pasa otra como primer parametro)
set OUT=dist2
if not [%~1]==[] set OUT=%~1

REM --- JDK 21 (ruta indicada; si no existe, la instalada en esta PC)
set JAVA_HOME=C:\D\Desarrollo\Software\Java\jdk-21.0.11
if not exist "%JAVA_HOME%\bin\jpackage.exe" set JAVA_HOME=C:\D\Desarrollo\Software\Java\jdk-21.0.13.0.2
if not exist "%JAVA_HOME%\bin\jpackage.exe" (
    echo ERROR: no se encontro un JDK 21 con jpackage. Edita JAVA_HOME en este archivo.
    exit /b 1
)
set PATH=%JAVA_HOME%\bin;%PATH%

echo [1/6] Compilando JAR con Maven...
call mvn package -q -DskipTests
if errorlevel 1 ( echo ERROR: Maven fallo. & exit /b 1 )

echo [2/6] Detectando modulos con jdeps...
set MODS=
for /f "delims=" %%m in ('jdeps --multi-release 21 --ignore-missing-deps --print-module-deps target\youtube-downloader-%VER%.jar') do set MODS=%%m
REM modulos extra: TLS/curvas EC, logging, xml
REM java.desktop + jdk.unsupported: tema FlatLaf (Darcula) e iconos SVG
set MODS=%MODS%,java.desktop,java.logging,java.xml,java.management,jdk.crypto.ec,jdk.unsupported
echo     %MODS%

echo [3/6] Creando runtime reducido con jlink...
if exist build\runtime rmdir /s /q build\runtime
jlink --add-modules %MODS% --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output build\runtime
if errorlevel 1 ( echo ERROR: jlink fallo. & exit /b 1 )

echo [4/6] Creando app-image con jpackage...
if exist build\input rmdir /s /q build\input
mkdir build\input
copy /y target\youtube-downloader-%VER%.jar build\input\ >nul
if exist %OUT%\%APP% rmdir /s /q %OUT%\%APP%
if not exist %OUT% mkdir %OUT%
jpackage --type app-image --name %APP% --app-version %VER% --input build\input ^
  --main-jar youtube-downloader-%VER%.jar --main-class com.ytdownloader.Main ^
  --runtime-image build\runtime --dest %OUT% --icon packaging\app.ico ^
  --java-options "-Dytdownloader.home=$APPDIR\.." --java-options "-Dfile.encoding=UTF-8"
if errorlevel 1 ( echo ERROR: jpackage fallo. & exit /b 1 )

echo [5/6] Copiando herramientas (tools\) a la app...
mkdir %OUT%\%APP%\tools
copy /y tools\yt-dlp.exe %OUT%\%APP%\tools\ >nul
REM adb (Android platform-tools, Apache-2.0) para enviar al telefono
if exist tools\adb.exe (
    copy /y tools\adb.exe %OUT%\%APP%\tools\ >nul
    copy /y tools\AdbWinApi.dll %OUT%\%APP%\tools\ >nul
    copy /y tools\AdbWinUsbApi.dll %OUT%\%APP%\tools\ >nul
) else (
    echo AVISO: tools\adb.exe no encontrado: la funcion "Enviar al telefono" no estara disponible.
)
set FF=
for /d %%d in (tools\ffmpeg*) do if exist "%%d\bin\ffmpeg.exe" set FF=%%d\bin
if defined FF (
    copy /y "%FF%\ffmpeg.exe" %OUT%\%APP%\tools\ >nul
    copy /y "%FF%\ffprobe.exe" %OUT%\%APP%\tools\ >nul
) else if exist tools\ffmpeg.exe (
    copy /y tools\ffmpeg.exe %OUT%\%APP%\tools\ >nul
) else (
    echo AVISO: ffmpeg no encontrado en tools\. Copialo a %OUT%\%APP%\tools\ manualmente.
)
mkdir %OUT%\%APP%\config
copy /y docs\LEEME.txt %OUT%\%APP%\config\LEEME.txt >nul
copy /y docs\GUIA_INICIO.txt %OUT%\%APP%\GUIA_INICIO.txt >nul

echo [6/6] Creando ZIP...
if exist %OUT%\%APP%.zip del %OUT%\%APP%.zip
powershell -NoProfile -Command "Compress-Archive -Path '%OUT%\%APP%' -DestinationPath '%OUT%\%APP%.zip' -CompressionLevel Optimal"

REM --- Instalador .exe (opcional): requiere WiX Toolset en el PATH
set WIX=
where candle.exe >nul 2>&1 && set WIX=1
where wix.exe >nul 2>&1 && set WIX=1
if defined WIX (
    echo Creando instalador con WiX...
    jpackage --type exe --name %APP% --app-version %VER% --app-image %OUT%\%APP% --dest %OUT% --win-menu --win-shortcut --win-dir-chooser
) else (
    echo WiX Toolset no esta instalado: se omite el instalador .exe. Instala WiX Toolset 3.x ^(https://github.com/wixtoolset/wix3/releases^), agregalo al PATH y reejecuta.
)
echo.
echo Listo: %OUT%\%APP%\%APP%.exe  y  %OUT%\%APP%.zip
endlocal