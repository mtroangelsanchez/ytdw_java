# YouTube Downloader

Aplicación de escritorio para Windows (Java Swing) que descarga videos y playlists de YouTube en MP3 o MP4, lee el historial y las playlists de tu cuenta de Google y envía la música a teléfonos Android por cable USB.

![Pestaña Descargar URL](docs/img/descargar.png)

## Descarga

Versión actual: **[Beta v1 (v1.0.0-beta)](https://github.com/mtroangelsanchez/ytdw_java/releases/tag/v1.0.0-beta)**. Descarga el archivo `YouTubeDownloader-v1.0.0-beta-windows.zip`.

## Funciones

- Descarga en **MP3** (VBR, mejor calidad) o **MP4**, de un video o de una playlist completa.
- Las playlists se numeran en orden: `01 - Título.mp3`, `02 - Título.mp3`, ...
- Etiquetas **ID3** en los MP3: título, artista, álbum (nombre de la playlist), número de pista, fecha y carátula (miniatura del video).
- **Cuenta de Google**: historial de reproducción y tus playlists. El historial se lee con las cookies del navegador que elijas en el selector (Chrome, Edge, Firefox, etc.).
- **Enviar al teléfono**: copia la música a 1, 2 o 3 teléfonos Android a la vez por USB/ADB, en `/sdcard/Music/<carpeta>` (por defecto `miplaylistytb`).
- Tema oscuro tipo IntelliJ (FlatLaf) con iconos SVG.
- Autónoma: incluye su propio runtime de Java, no necesitas instalar Java.

| Cuenta Google | Enviar al teléfono |
|---|---|
| ![Pestaña Cuenta Google](docs/img/cuenta_google.png) | ![Pestaña Enviar al teléfono](docs/img/enviar_telefono.png) |

## Inicio rápido (usuarios)

1. Descarga el ZIP de la [release Beta v1](https://github.com/mtroangelsanchez/ytdw_java/releases/tag/v1.0.0-beta).
2. Extráelo completo en una carpeta con permiso de escritura (por ejemplo `C:\Apps`).
3. Ejecuta `YouTubeDownloader\YouTubeDownloader.exe`.
4. Lee `GUIA_INICIO.txt` (junto al exe) para los pasos detallados.

### Credenciales de Google

Las credenciales **no vienen incluidas**. Cada usuario usa su propio cliente OAuth:

1. En [Google Cloud Console](https://console.cloud.google.com/) crea o elige un proyecto.
2. Habilita "YouTube Data API v3" y "Google Drive API".
3. Configura la pantalla de consentimiento OAuth (Externo) y agrega tu correo en "Usuarios de prueba".
4. Crea un "ID de cliente de OAuth" de tipo "Aplicación de escritorio" y descarga el JSON.
5. En la app: pestaña "Cuenta Google" > "Iniciar Sesión" y selecciona el JSON.

Las credenciales y los tokens se guardan en `%APPDATA%\YouTubeDownloader\`. No los compartas.

### Teléfono Android

1. Ajustes > Acerca del teléfono: toca 7 veces "Número de compilación" para activar las Opciones de desarrollador.
2. Opciones de desarrollador: activa "Depuración USB".
3. Conecta el cable en modo "Transferencia de archivos" y acepta el aviso "Permitir depuración USB".
4. En la app: pestaña "Enviar al teléfono" > "Detectar", marca los teléfonos y pulsa "Enviar al teléfono".

Si el teléfono no aparece, consulta la sección 9 "Solución de problemas de ADB" en [docs/GUIA_INICIO.txt](docs/GUIA_INICIO.txt).

## Compilar desde el código (desarrolladores)

Requisitos: JDK 21 (con `jpackage`) y Maven.

```bat
mvn package -DskipTests
```

La carpeta `tools\` no está en git. Antes de empaquetar, copia ahí:

| Archivo | Origen |
|---|---|
| `yt-dlp.exe` | [yt-dlp releases](https://github.com/yt-dlp/yt-dlp/releases/latest) |
| `ffmpeg.exe`, `ffprobe.exe` | Build de Windows desde [ffmpeg.org](https://ffmpeg.org/download.html) (por ejemplo gyan.dev o BtbN). Puedes dejar la carpeta extraída `tools\ffmpeg-*\bin\` |
| `adb.exe`, `AdbWinApi.dll`, `AdbWinUsbApi.dll` | [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) |

Después ejecuta:

```bat
empaquetar.bat
```

Genera `dist\YouTubeDownloader\YouTubeDownloader.exe` y `dist\YouTubeDownloader.zip`. Puedes indicar otra carpeta de salida como primer parámetro (`empaquetar.bat salida`). Si el JDK está en otra ruta, edita `JAVA_HOME` en el script.

## Estructura del proyecto

```
├── src/main/java/com/ytdownloader/
│   ├── Main.java                  # Punto de entrada (GUI o consola)
│   ├── YouTubeDownloaderGUI.java  # Interfaz (3 pestañas)
│   ├── DownloadEngine.java        # Descargas con yt-dlp/ffmpeg, ID3
│   ├── CLIRunner.java             # Modo consola (picocli)
│   ├── GoogleAuthService.java     # OAuth 2.0 con Google
│   ├── YouTubeHistoryService.java # Historial y playlists
│   ├── GoogleDriveService.java    # Subida a Google Drive
│   ├── AdbService.java            # Envío a teléfonos Android
│   └── Theme.java                 # Tema FlatLaf e iconos
├── src/main/resources/icons/      # Iconos SVG
├── packaging/                     # Icono de la app (app.ico)
├── docs/                          # GUIA_INICIO.txt, LEEME.txt, capturas
├── tools/                         # yt-dlp, ffmpeg, adb (no está en git)
├── pom.xml
└── empaquetar.bat                 # Genera dist\
```

## Componentes de terceros

| Componente | Licencia |
|---|---|
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | Unlicense |
| [FFmpeg](https://ffmpeg.org/) | LGPL o GPL, según el build |
| [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) (adb) | Apache-2.0 |
| [FlatLaf](https://github.com/JFormDesigner/FlatLaf) | Apache-2.0 |
| Google API Client Libraries (OAuth, YouTube, Drive, HTTP) | Apache-2.0 |
| [picocli](https://picocli.info/) | Apache-2.0 |

## Licencia

Este proyecto se distribuye bajo la GNU General Public License v3.0. Consulta el archivo [LICENSE](LICENSE).

## Aviso legal

Úsala solo para uso personal. Respeta los [Términos de servicio de YouTube](https://www.youtube.com/t/terms) y los derechos de autor: descarga únicamente contenido propio o que tengas permiso de descargar.
