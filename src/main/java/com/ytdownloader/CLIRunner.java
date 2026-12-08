package com.ytdownloader;

import java.io.File;
import java.util.List;

/**
 * Headless CLI mode runner.
 */
public class CLIRunner {

    private final DownloadEngine engine = new DownloadEngine();

    public void run(Main args) {
        engine.setListener(new DownloadEngine.DownloadListener() {
            @Override public void onLog(String message) { System.out.println(message); }
            @Override public void onProgress(double percent) {
                System.out.printf("\r  Progreso: %.1f%%", percent);
            }
            @Override public void onStatusChange(String status) {
                System.out.println("\n  [" + status + "]");
            }
            @Override public void onComplete(int exitCode) {
                System.out.println(exitCode == 0 ? "\n✅ Completado" : "\n❌ Error: " + exitCode);
            }
        });

        File baseDir = DownloadEngine.getBaseDir();
        GoogleAuthService authService = new GoogleAuthService(baseDir);

        // Google login
        if (args.login || args.history || args.upload) {
            try {
                System.out.println("🔑 Autenticando con Google...");
                authService.authorize();
                System.out.println("✅ Sesión iniciada.");
            } catch (Exception e) {
                System.err.println("❌ Error de autenticación: " + e.getMessage());
                return;
            }
        }

        // Download from history
        if (args.history) {
            downloadHistory(authService, args);
            return;
        }

        // Upload to Drive
        if (args.upload) {
            uploadToDrive(authService, args);
            return;
        }

        // Download URL
        if (args.url != null) {
            downloadUrl(args);
        }
    }

    private void downloadUrl(Main args) {
        String ytDlp = engine.findYtDlp();
        String ffmpeg = engine.findFfmpeg();
        if (ytDlp == null) { System.err.println("❌ yt-dlp no encontrado."); return; }

        File outputDir = new File(args.outputDir != null ? args.outputDir : getDefaultOutputDir());
        if (!outputDir.exists()) outputDir.mkdirs();

        DownloadEngine.Format format = parseFormat(args.format);
        boolean detectLyrics = args.detectLyrics && format == DownloadEngine.Format.ORIGINAL && args.playlist;

        System.out.println("🎬 Descargando: " + args.url);
        System.out.println("📂 Destino: " + outputDir.getAbsolutePath());
        System.out.println("🎵 Formato: " + format + " | Calidad: " + args.quality);

        try {
            if (detectLyrics && args.playlist) {
                downloadWithLyrics(ytDlp, ffmpeg, args.url, outputDir, args.quality, args.subfolder, args);
            } else {
                List<String> cmd = engine.buildCommand(ytDlp, ffmpeg, args.url, outputDir,
                        format, args.quality, !args.playlist, args.subfolder, !args.noId3);
                int exitCode = engine.runProcess(cmd);
                System.out.println(exitCode == 0 ? "\n✅ Completado" : "\n❌ Error: " + exitCode);
            }
        } catch (Exception e) {
            System.err.println("❌ Error: " + e.getMessage());
        }
    }

    private void downloadWithLyrics(String ytDlp, String ffmpeg, String url,
            File outputDir, String quality, boolean subfolder, Main args) throws Exception {
        System.out.println("🔍 Escaneando playlist...");
        List<String[]> videos = engine.getPlaylistInfo(ytDlp, url);
        if (videos.isEmpty()) { System.err.println("❌ No se encontraron videos."); return; }

        int lc = 0;
        for (String[] v : videos) if (DownloadEngine.isLyricsTitle(v[1])) lc++;
        System.out.println("📋 " + videos.size() + " videos: " + lc + " lyrics→MP3, " + (videos.size() - lc) + " videos");

        int errors = 0;
        for (int i = 0; i < videos.size(); i++) {
            if (engine.isCancelled()) break;
            String[] video = videos.get(i);
            boolean isLyrics = DownloadEngine.isLyricsTitle(video[1]);
            DownloadEngine.Format fmt = isLyrics ? DownloadEngine.Format.MP3 : DownloadEngine.Format.ORIGINAL;
            System.out.println("\n[" + (i + 1) + "/" + videos.size() + "] "
                    + (isLyrics ? "🎤 MP3" : "📺") + " → " + video[1]);
            List<String> cmd = engine.buildCommand(ytDlp, ffmpeg, video[0], outputDir, fmt, quality, true, subfolder, !args.noId3);
            if (engine.runProcess(cmd) != 0) errors++;
        }
        System.out.println("\n✅ " + videos.size() + " videos, " + errors + " errores");
    }

    private void downloadHistory(GoogleAuthService authService, Main args) {
        try {
            YouTubeHistoryService historyService = new YouTubeHistoryService(authService);
            String playlistId = historyService.getLikedPlaylistId();
            System.out.println("📋 Obteniendo likes (máx " + args.maxVideos + ")...");
            List<String[]> videos = historyService.getPlaylistVideos(playlistId, args.maxVideos);
            System.out.println("✅ " + videos.size() + " videos encontrados.");

            String ytDlp = engine.findYtDlp();
            String ffmpeg = engine.findFfmpeg();
            if (ytDlp == null) { System.err.println("❌ yt-dlp no encontrado."); return; }

            File outputDir = new File(args.outputDir != null ? args.outputDir : getDefaultOutputDir());
            if (!outputDir.exists()) outputDir.mkdirs();
            DownloadEngine.Format format = parseFormat(args.format);

            int errors = 0;
            for (int i = 0; i < videos.size(); i++) {
                String[] v = videos.get(i);
                System.out.println("\n[" + (i + 1) + "/" + videos.size() + "] " + v[1]);
                List<String> cmd = engine.buildCommand(ytDlp, ffmpeg, v[0], outputDir,
                        format, args.quality, true, args.subfolder, !args.noId3);
                if (engine.runProcess(cmd) != 0) errors++;
            }
            System.out.println("\n✅ " + videos.size() + " videos, " + errors + " errores");
        } catch (Exception e) {
            System.err.println("❌ Error: " + e.getMessage());
        }
    }

    private void uploadToDrive(GoogleAuthService authService, Main args) {
        try {
            File outputDir = new File(args.outputDir != null ? args.outputDir : getDefaultOutputDir());
            if (!outputDir.exists() || outputDir.listFiles() == null) {
                System.err.println("❌ Carpeta vacía: " + outputDir);
                return;
            }

            GoogleDriveService driveService = new GoogleDriveService(authService);
            System.out.println("☁️ Subiendo a Google Drive...");
            String folderId = driveService.getOrCreateFolder();
            System.out.println("📁 Carpeta: YouTubeDescargas (ID: " + folderId + ")");

            driveService.uploadDirectory(outputDir, folderId,
                    new GoogleDriveService.UploadProgressListener() {
                        @Override public void onUploaded(String f) { System.out.println("  ✅ " + f); }
                        @Override public void onSkipped(String f) { System.out.println("  ⏭️ " + f + " (existe)"); }
                    });
            System.out.println("✅ Subida completada.");
        } catch (Exception e) {
            System.err.println("❌ Error Drive: " + e.getMessage());
        }
    }

    private DownloadEngine.Format parseFormat(String f) {
        if (f == null) return DownloadEngine.Format.ORIGINAL;
        switch (f.toLowerCase()) {
            case "mp3": return DownloadEngine.Format.MP3;
            case "mp4": return DownloadEngine.Format.MP4;
            default: return DownloadEngine.Format.ORIGINAL;
        }
    }

    private String getDefaultOutputDir() {
        return System.getProperty("user.home") + File.separator + "Downloads"
                + File.separator + "YouTubeDescargas";
    }
}
