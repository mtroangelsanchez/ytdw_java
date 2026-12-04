# YouTube Playlist Downloader

Aplicación de escritorio en Java (Swing) para descargar videos y playlists de YouTube con múltiples formatos, selector de calidad, detección inteligente de audio/lyrics, integración con cuenta Google para historial y subida automática a Google Drive.

## Requisitos

| Componente | Descripción | Enlace |
|---|---|---|
| Java JDK 8+ | Compilar y ejecutar | [Adoptium](https://adoptium.net/) |
| yt-dlp | Motor de descarga | [GitHub Releases](https://github.com/yt-dlp/yt-dlp/releases/latest) |
| ffmpeg | Conversión MP3/MP4 (opcional para modo Original) | [ffmpeg.org](https://ffmpeg.org/download.html) |

## Instalación rápida

1. Clona o descarga este proyecto
2. Descarga `yt-dlp.exe` y colócalo en la carpeta `tools/`
3. Descarga ffmpeg, extrae el zip y coloca la carpeta completa dentro de `tools/` (el programa busca `ffmpeg.exe` recursivamente hasta 3 niveles de profundidad)
4. Ejecuta `compilar_y_ejecutar.bat`

## Estructura del proyecto

```
programa_download_videos/
├── src/com/ytdownloader/
│   ├── Main.java                    # Punto de entrada
│   ├── YouTubeDownloaderGUI.java    # Interfaz gráfica principal (2 pestañas)
│   ├── GoogleAuthHelper.java        # OAuth2 con Google (sin librerías externas)
│   ├── YouTubeHistoryHelper.java    # YouTube Data API v3 - historial/likes
│   └── GoogleDriveHelper.java       # Google Drive API v3 - subida de archivos
├── tools/                           # yt-dlp.exe y ffmpeg aquí
├── config/
│   ├── google_credentials.json      # Client ID y Secret de Google OAuth2
│   └── google_token.json            # Token de sesión (se genera automáticamente)
├── bin/                             # Archivos compilados (se genera)
├── compilar.bat                     # Solo compilar
├── ejecutar.bat                     # Solo ejecutar
├── compilar_y_ejecutar.bat          # Compilar + ejecutar en un paso
├── README.md                        # Este archivo
└── PROMPT_REPRODUCCION.md           # Prompt para recrear en cualquier lenguaje
```

## Funcionalidades

### Pestaña 1: Descargar URL

- **Campo URL**: Pegar URL de video individual o playlist de YouTube
- **Modo**: "Playlist completa" o "Solo este video"
  - Auto-detección: al pegar una URL con `list=` y `watch?v=` selecciona "Solo este video"; si solo tiene `list=` selecciona "Playlist completa"
- **Formato** (3 opciones, por defecto "Original"):
  - MP3 (Solo Audio): extrae audio y convierte a MP3 con ffmpeg
  - MP4 (Video): descarga video+audio y merge a MP4
  - Original (Sin convertir): descarga el mejor formato disponible sin conversión
- **Selector de calidad** (visible solo en modo Original):
  - 2160p (4K), 1440p (2K), 1080p (Full HD), 720p (HD), 480p, 360p, Mejor disponible
  - Por defecto: 1080p. Si no está disponible, usa la mejor calidad por debajo
- **Auto-detectar lyrics** (checkbox, visible en modo Original + Playlist):
  - Si el título contiene: lyrics, lyric, letra, letras, audio oficial, official audio, audio only, solo audio
  - Ese video se descarga como MP3 automáticamente, el resto como video
  - Pre-escanea la playlist con `--flat-playlist` y muestra resumen antes de descargar
- **Crear subcarpeta** (checkbox, desactivado por defecto):
  - Desactivado: archivos directo en `carpeta_destino/MP3/` o `carpeta_destino/Videos/`
  - Activado: `carpeta_destino/MP3/nombre_playlist/` o `carpeta_destino/Videos/nombre_playlist/`
- **Separación por tipo**: los MP3 van a subcarpeta `MP3/`, los videos a `Videos/`
- **Carpeta destino**: editable + botón explorador. Por defecto: `~/Downloads/YouTubeDescargas/`
- **Barra de progreso**: parsea la salida de yt-dlp en tiempo real, muestra porcentaje
- **Log en tiempo real**: consola oscura estilo terminal con emojis informativos
- **Cancelar**: mata el proceso de yt-dlp inmediatamente

### Pestaña 2: Cuenta Google

#### Historial de YouTube
- Iniciar sesión con Google OAuth2 (abre navegador, callback en localhost:8585)
- Fuentes disponibles: "Videos que me gustan" o "Actividad reciente"
- Selector de cantidad máxima de videos (1-500)
- Lista seleccionable con multi-selección (Ctrl+A para todos)
- Descargar los videos seleccionados con el formato/calidad configurado en la pestaña 1

#### Subir a Google Drive
- Sube todos los archivos de la carpeta de descargas a Drive
- Crea carpeta "YouTubeDescargas" en Drive si no existe
- Respeta subcarpetas (MP3/, Videos/, playlists)
- Salta archivos que ya existen en Drive
- Upload resumable para archivos grandes
- Progreso en tiempo real

### Configuración de Google OAuth2

1. Ir a [Google Cloud Console](https://console.cloud.google.com/)
2. Crear proyecto (o usar existente)
3. Habilitar APIs: "YouTube Data API v3" y "Google Drive API"
4. Crear credenciales OAuth 2.0 tipo "Aplicación de escritorio"
5. Agregar `http://localhost:8585` como URI de redirección autorizada
6. Editar `config/google_credentials.json`:
```json
{
  "client_id": "123456789-xxxxx.apps.googleusercontent.com",
  "client_secret": "GOCSPX-xxxxx"
}
```

## Detalles técnicos

- **Sin dependencias externas**: todo el proyecto usa solo Java estándar (Swing, java.net, java.io)
- **Google APIs via REST**: HttpURLConnection directo, sin librerías de Google
- **Parseo JSON manual**: extractores simples sin Jackson/Gson
- **OAuth2 completo**: authorization code flow con refresh token persistido
- **Lectura de proceso char-by-char**: evita bloqueos por `\r` de ffmpeg
- **stderr drenado en hilo separado**: previene deadlock de pipes
- **ffmpeg silenciado**: `--ppa "ffmpeg:-loglevel quiet -nostats"` evita bloqueo de buffer
- **Búsqueda recursiva de herramientas**: encuentra ffmpeg.exe dentro de zips extraídos con subcarpetas
- **Compilación con BAT**: apunta a JDK específico en `C:\D\Desarrollo\Software\Java\jdk-21.0.10`

## Comandos yt-dlp por formato

```bash
# MP3
yt-dlp --no-playlist --newline --progress --no-check-certificates \
  --ppa "ffmpeg:-loglevel quiet -nostats" --ffmpeg-location <ruta_ffmpeg> \
  -f bestaudio/best -x --audio-format mp3 --audio-quality 0 \
  -o "<destino>/MP3/%(title)s.%(ext)s" <URL>

# MP4
yt-dlp --no-playlist --newline --progress --no-check-certificates \
  --ppa "ffmpeg:-loglevel quiet -nostats" --ffmpeg-location <ruta_ffmpeg> \
  -f "bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo+bestaudio/best" \
  --merge-output-format mp4 \
  -o "<destino>/Videos/%(title)s.%(ext)s" <URL>

# Original (1080p)
yt-dlp --no-playlist --newline --progress --no-check-certificates \
  -f "best[height<=1080]/best" \
  -o "<destino>/Videos/%(title)s.%(ext)s" <URL>
```

## Archivos BAT

Los tres BAT configuran `JAVA_HOME` apuntando a `C:\D\Desarrollo\Software\Java\jdk-21.0.10`. Si tu JDK está en otra ruta, edita la línea `set JAVA_HOME=...` en los BAT.

| Archivo | Función |
|---|---|
| `compilar.bat` | Solo compila los .java a bin/ |
| `ejecutar.bat` | Solo ejecuta (requiere compilar primero) |
| `compilar_y_ejecutar.bat` | Compila y ejecuta en un paso |
