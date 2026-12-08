package com.ytdownloader;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import javax.swing.*;

@Command(name = "ytdownloader", mixinStandardHelpOptions = true, version = "2.0.0",
        description = "Descarga videos y playlists de YouTube en MP3, MP4 o formato original.")
public class Main implements Runnable {

    @Option(names = {"-c", "--cli"}, description = "Ejecutar en modo consola (sin GUI)")
    boolean cliMode = false;

    @Option(names = {"-u", "--url"}, description = "URL del video o playlist")
    String url;

    @Option(names = {"-f", "--format"}, description = "Formato: mp3, mp4, original (default: original)")
    String format = "original";

    @Option(names = {"-q", "--quality"}, description = "Calidad: 2160, 1440, 1080, 720, 480, 360, best (default: 1080)")
    String quality = "1080";

    @Option(names = {"-o", "--output"}, description = "Carpeta de destino")
    String outputDir;

    @Option(names = {"--playlist"}, description = "Descargar playlist completa")
    boolean playlist = false;

    @Option(names = {"--subfolder"}, description = "Crear subcarpeta por playlist")
    boolean subfolder = false;

    @Option(names = {"--lyrics"}, description = "Auto-detectar lyrics como MP3")
    boolean detectLyrics = false;

    @Option(names = {"--no-id3"}, description = "No escribir etiquetas ID3 (título, artista, álbum, carátula) en los MP3")
    boolean noId3 = false;

    @Option(names = {"--login"}, description = "Iniciar sesión con Google")
    boolean login = false;

    @Option(names = {"--history"}, description = "Descargar historial de likes (requiere --login)")
    boolean history = false;

    @Option(names = {"--upload"}, description = "Subir descargas a Google Drive (requiere --login)")
    boolean upload = false;

    @Option(names = {"--max-videos"}, description = "Máximo de videos del historial (default: 20)")
    int maxVideos = 20;

    public static void main(String[] args) {
        if (args.length == 0) {
            // No arguments = GUI mode
            launchGUI();
        } else {
            int exitCode = new CommandLine(new Main()).execute(args);
            System.exit(exitCode);
        }
    }

    @Override
    public void run() {
        if (cliMode || url != null || login || history || upload) {
            runCLI();
        } else {
            launchGUI();
        }
    }

    private static void launchGUI() {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception e) { /* fallback */ }
            new YouTubeDownloaderGUI().setVisible(true);
        });
    }

    private void runCLI() {
        CLIRunner cli = new CLIRunner();
        cli.run(this);
    }
}
