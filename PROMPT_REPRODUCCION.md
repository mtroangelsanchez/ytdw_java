# Prompt para Reproducir: YouTube Playlist Downloader

> Usa este prompt para pedirle a cualquier IA que genere esta misma aplicación
> en el lenguaje, framework o plataforma que necesites.

---

## PROMPT

```
Desarrolla una aplicación con interfaz gráfica llamada "YouTube Playlist Downloader"
que permita descargar videos y playlists de YouTube, con integración de cuenta Google
para historial y subida a Google Drive. Usa yt-dlp como motor de descarga (proceso
externo) y ffmpeg para conversión. Sin dependencias externas — solo librerías estándar
del lenguaje.

La aplicación tiene 2 pestañas/secciones principales:

================================================================
PESTAÑA 1: DESCARGAR URL
================================================================

1. CAMPO URL
   - Campo de texto para pegar URL de video o playlist de YouTube
   - Validar que contenga "youtube.com" o "youtu.be"

2. SELECTOR DE MODO (2 opciones)
   - "Playlist completa": descarga todos los videos de la playlist
   - "Solo este video": descarga únicamente el video de la URL
   - Auto-detección al pegar URL:
     - Si tiene "list=" sin "watch?v=" → Playlist completa
     - Si tiene "watch?v=" (con o sin "list=") → Solo este video
     - Si no tiene "list=" → Solo este video

3. SELECTOR DE FORMATO (3 opciones, por defecto "Original")
   - "MP3 (Solo Audio)": descarga audio y convierte a MP3
   - "MP4 (Video)": descarga video+audio, merge a MP4
   - "Original (Sin convertir)": descarga sin conversión

4. SELECTOR DE CALIDAD (visible solo en modo "Original")
   - Opciones: 2160p (4K), 1440p (2K), 1080p (Full HD), 720p (HD), 480p, 360p,
     Mejor disponible
   - Por defecto: 1080p (Full HD)
   - Formato yt-dlp: "best[height<=XXXX]/best"

5. CHECKBOX AUTO-DETECTAR LYRICS (visible solo en Original + Playlist, activado por defecto)
   - Si el título del video contiene: "lyrics", "lyric", "letra", "letras",
     "audio oficial", "official audio", "audio only", "solo audio"
   - Ese video se descarga como MP3 en vez de video
   - Requiere pre-escaneo con: yt-dlp --flat-playlist --print url --print title
   - Mostrar resumen: "X lyrics→MP3, Y videos→calidad seleccionada"
   - Luego descarga cada video individualmente con formato apropiado

6. CHECKBOX CREAR SUBCARPETA (desactivado por defecto)
   - Desactivado: archivos en carpeta_destino/MP3/ o carpeta_destino/Videos/
   - Activado: carpeta_destino/MP3/nombre_playlist/ o carpeta_destino/Videos/nombre_playlist/

7. SEPARACIÓN POR TIPO
   - Los archivos MP3 siempre van a subcarpeta "MP3/"
   - Los archivos de video siempre van a subcarpeta "Videos/"
   - Esto aplica independientemente del checkbox de subcarpeta

8. CARPETA DE DESTINO
   - Campo editable + botón explorador de carpetas
   - Por defecto: ~/Downloads/YouTubeDescargas/
   - Crear automáticamente si no existe

9. BOTÓN DESCARGAR
   - Ejecuta en hilo separado (no bloquear UI)
   - Deshabilita todos los controles durante descarga

10. BOTÓN CANCELAR
    - Mata el proceso yt-dlp inmediatamente (kill/destroyForcibly)

11. BARRA DE PROGRESO
    - Indeterminada al inicio
    - Parsear "[download] XX.X%" de la salida de yt-dlp
    - Mostrar porcentaje numérico
    - Para playlists con lyrics: mostrar N/Total

12. LOG EN TIEMPO REAL (consola oscura estilo terminal)
    - Fuente monoespaciada, fondo oscuro (#1E1E1E), texto claro
    - Auto-scroll al final
    - Emojis informativos: 🎬 🎵 📂 📁 📺 🎤 🔗 ✅ ❌ ⚠️ ⛔ ☁️

================================================================
PESTAÑA 2: CUENTA GOOGLE
================================================================

13. SECCIÓN LOGIN
    - Botón "Iniciar Sesión con Google"
    - OAuth2 Authorization Code Flow:
      a. Abrir navegador con URL de autorización de Google
      b. Servidor HTTP local en puerto 8585 para recibir callback
      c. Intercambiar código por access_token + refresh_token
      d. Persistir tokens en config/google_token.json
      e. Refresh automático cuando el token expira
    - Scopes: youtube.readonly, drive.file
    - Redirect URI: http://localhost:8585
    - Botón "Cerrar Sesión" (borra tokens)

14. HISTORIAL DE YOUTUBE (YouTube Data API v3)
    - Selector de fuente: "Videos que me gustan" o "Actividad reciente"
    - Spinner para cantidad máxima (1-500, default 20)
    - Botón "Obtener Historial"
    - Lista seleccionable con multi-selección
    - Botón "Descargar Seleccionados":
      descarga con el formato/calidad de la pestaña 1
    - API endpoints:
      - GET /channels?part=contentDetails&mine=true → obtener playlist IDs
      - GET /playlistItems?part=snippet&playlistId=XX → listar videos
      - GET /activities?part=snippet,contentDetails&mine=true → actividad

15. SUBIR A GOOGLE DRIVE (Google Drive API v3)
    - Botón "Subir a Google Drive"
    - Crea carpeta "YouTubeDescargas" en Drive si no existe
    - Sube recursivamente todos los archivos de la carpeta de descargas
    - Respeta subcarpetas (MP3/, Videos/, playlists)
    - Salta archivos que ya existen en Drive (busca por nombre en carpeta)
    - Upload resumable para archivos grandes:
      a. POST /upload/drive/v3/files?uploadType=resumable (metadata JSON)
      b. PUT a la Location URL devuelta (contenido del archivo)
    - Progreso en tiempo real por archivo
    - API endpoints:
      - GET /drive/v3/files?q=name='X' and 'parentId' in parents → buscar
      - POST /drive/v3/files (metadata JSON) → crear carpeta
      - POST /upload/drive/v3/files?uploadType=resumable → iniciar upload

16. CONFIGURACIÓN OAUTH2
    - Archivo config/google_credentials.json:
      {"client_id": "...", "client_secret": "..."}
    - Si no existe, crear template y mostrar instrucciones al usuario
    - Token URL: https://oauth2.googleapis.com/token
    - Auth URL: https://accounts.google.com/o/oauth2/v2/auth

================================================================
COMANDOS yt-dlp POR FORMATO
================================================================

MP3 (Solo Audio) → va a carpeta MP3/:
  yt-dlp --no-playlist --newline --progress --no-check-certificates
         --ppa "ffmpeg:-loglevel quiet -nostats"
         --ffmpeg-location <ruta_completa_ffmpeg_exe>
         -f bestaudio/best -x --audio-format mp3 --audio-quality 0
         -o "<destino>/MP3/%(title)s.%(ext)s"
         <URL>

MP4 (Video) → va a carpeta Videos/:
  yt-dlp --no-playlist --newline --progress --no-check-certificates
         --ppa "ffmpeg:-loglevel quiet -nostats"
         --ffmpeg-location <ruta_completa_ffmpeg_exe>
         -f "bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo+bestaudio/best"
         --merge-output-format mp4
         -o "<destino>/Videos/%(title)s.%(ext)s"
         <URL>

Original con calidad (ej 1080p) → va a carpeta Videos/:
  yt-dlp --no-playlist --newline --progress --no-check-certificates
         -f "best[height<=1080]/best"
         -o "<destino>/Videos/%(title)s.%(ext)s"
         <URL>

Con subcarpeta de playlist activada, el template cambia a:
  "<destino>/MP3|Videos/%(playlist_title,title)s/%(playlist_index&{:02d} - |)s%(title)s.%(ext)s"

Para playlist completa usar --yes-playlist en vez de --no-playlist.

================================================================
DETECCIÓN DE HERRAMIENTAS
================================================================

Buscar yt-dlp y ffmpeg en este orden:
1. Carpeta "tools/" junto al programa (búsqueda recursiva hasta 3 niveles,
   para soportar zips extraídos con subcarpetas como ffmpeg-xxx/bin/ffmpeg.exe)
2. En el PATH del sistema (comando "where" en Windows, "which" en Linux/Mac)

--ffmpeg-location recibe la RUTA COMPLETA al ejecutable ffmpeg (no el directorio).

================================================================
DETALLES TÉCNICOS CRÍTICOS
================================================================

- Leer stdout del proceso CARÁCTER POR CARÁCTER (no readLine) para manejar
  \r de ffmpeg que bloquea readLine esperando \n que nunca llega
- Separar stdout y stderr: NO usar redirectErrorStream(true)
- Drenar stderr en un hilo daemon separado (leer y descartar) para evitar
  deadlock de pipes del sistema operativo
- Silenciar ffmpeg con: --ppa "ffmpeg:-loglevel quiet -nostats"
- Usar --newline para que yt-dlp imprima progreso línea por línea
- Usar --no-check-certificates para evitar errores SSL
- Variable de cancelación debe ser volatile/thread-safe
- Todas las actualizaciones de UI desde hilos de descarga deben hacerse
  en el hilo de UI (SwingUtilities.invokeLater / runOnUiThread / etc.)
- Google APIs: usar HTTP puro (HttpURLConnection/fetch/requests), no SDKs
- JSON: parseo manual simple (buscar "key": "value"), no requiere librería

================================================================
IDIOMA DE LA INTERFAZ: ESPAÑOL
================================================================

Botones: "Descargar", "Cancelar", "Iniciar Sesión con Google", "Cerrar Sesión",
         "Obtener Historial", "Descargar Seleccionados", "Subir a Google Drive"
Labels: "URL:", "Modo:", "Formato:", "Calidad:", "Carpeta destino:", "Fuente:",
        "Máx videos:"
Opciones formato: "MP3 (Solo Audio)", "MP4 (Video)", "Original (Sin convertir)"
Opciones modo: "Playlist completa", "Solo este video"
Opciones calidad: "2160p (4K)", "1440p (2K)", "1080p (Full HD)", "720p (HD)",
                  "480p", "360p", "Mejor disponible"
Checkboxes: "Auto-detectar lyrics/audio → MP3",
            "Crear subcarpeta por playlist/video"
Pestañas: "📥 Descargar URL", "👤 Cuenta Google"
```

---

## Ejemplos de uso del prompt

Antepone el lenguaje/framework y pega el bloque completo:

- **Python + Tkinter**: "Usando Python 3 con Tkinter, [prompt]"
- **Python + PyQt**: "Usando Python 3 con PyQt6, [prompt]"
- **C# + WPF**: "Usando C# con WPF para Windows, [prompt]"
- **C# + MAUI**: "Usando C# con .NET MAUI multiplataforma, [prompt]"
- **Kotlin + Android**: "Usando Kotlin para una app Android con Jetpack Compose, [prompt]"
- **Swift + SwiftUI**: "Usando Swift con SwiftUI para macOS, [prompt]"
- **Flutter**: "Usando Flutter/Dart para app multiplataforma, [prompt]"
- **Electron + React + TypeScript**: "Usando Electron con React y TypeScript, [prompt]"
- **Rust + egui**: "Usando Rust con egui para escritorio, [prompt]"
- **Go + Fyne**: "Usando Go con Fyne para escritorio, [prompt]"
