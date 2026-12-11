package com.ytdownloader;

import java.io.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Core download engine using yt-dlp. Shared between GUI and CLI modes.
 */
public class DownloadEngine {

    public enum Format { MP3, MP4, ORIGINAL }

    private Process currentProcess;
    private volatile boolean cancelled = false;
    private DownloadListener listener;

    public interface DownloadListener {
        void onLog(String message);
        void onProgress(double percent);
        void onStatusChange(String status);
        void onComplete(int exitCode);
    }

    public void setListener(DownloadListener listener) {
        this.listener = listener;
    }

    public void cancel() {
        cancelled = true;
        if (currentProcess != null) currentProcess.destroyForcibly();
    }

    public boolean isCancelled() { return cancelled; }

    // --- Tool finding ---

    public String findYtDlp() {
        File td = getToolsDir();
        File f = new File(td, "yt-dlp.exe");
        if (f.exists()) return f.getAbsolutePath();
        f = new File(td, "yt-dlp");
        if (f.exists()) return f.getAbsolutePath();
        File found = findFileRecursive(td, isWindows() ? "yt-dlp.exe" : "yt-dlp", 3);
        if (found != null) return found.getAbsolutePath();
        return findInPath("yt-dlp");
    }

    public String findFfmpeg() {
        File td = getToolsDir();
        File f = new File(td, isWindows() ? "ffmpeg.exe" : "ffmpeg");
        if (f.exists()) return f.getAbsolutePath();
        File found = findFileRecursive(td, isWindows() ? "ffmpeg.exe" : "ffmpeg", 3);
        if (found != null) return found.getAbsolutePath();
        return findInPath("ffmpeg");
    }

    // --- Playlist scanning ---

    public List<String[]> getPlaylistInfo(String ytDlpPath, String url) {
        List<String[]> videos = new ArrayList<>();
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(ytDlpPath);
            cmd.add("--flat-playlist");
            cmd.add("--print"); cmd.add("url");
            cmd.add("--print"); cmd.add("title");
            cmd.add("--no-check-certificates");
            cmd.add(url);
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            List<String> lines = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) lines.add(line.trim());
            p.waitFor();
            for (int i = 0; i + 1 < lines.size(); i += 2) {
                String vUrl = lines.get(i);
                if (!vUrl.startsWith("http")) vUrl = "https://www.youtube.com/watch?v=" + vUrl;
                videos.add(new String[]{vUrl, lines.get(i + 1)});
            }
        } catch (Exception e) {
            log("❌ Error escaneo: " + e.getMessage());
        }
        return videos;
    }

    // --- Command building ---

    public List<String> buildCommand(String ytDlpPath, String ffmpegPath, String url,
            File outputDir, Format format, String quality, boolean singleVideo, boolean subfolder, boolean id3) {
        List<String> cmd = new ArrayList<>();
        cmd.add(ytDlpPath);
        cmd.add(singleVideo ? "--no-playlist" : "--yes-playlist");
        cmd.add("--newline");
        cmd.add("--progress");
        cmd.add("--no-check-certificates");
        cmd.add("--ppa"); cmd.add("ffmpeg:-loglevel quiet -nostats");

        if (ffmpegPath != null && format != Format.ORIGINAL) {
            cmd.add("--ffmpeg-location"); cmd.add(ffmpegPath);
        }

        String typeFolder = (format == Format.MP3) ? "MP3" : "Videos";
        String tmpl;
        if (subfolder) {
            tmpl = outputDir.getAbsolutePath() + File.separator + typeFolder + File.separator
                    + "%(playlist_title,title)s" + File.separator
                    + "%(playlist_index&{:02d} - |)s%(title)s.%(ext)s";
        } else {
            tmpl = outputDir.getAbsolutePath() + File.separator + typeFolder + File.separator
                    + "%(playlist_index&{:02d} - |)s%(title)s.%(ext)s";
        }

        switch (format) {
            case MP3:
                cmd.add("-f"); cmd.add("bestaudio/best");
                cmd.add("-x"); cmd.add("--audio-format"); cmd.add("mp3");
                cmd.add("--audio-quality"); cmd.add("0");
                if (id3) addId3Options(cmd);
                break;
            case MP4:
                cmd.add("-f"); cmd.add("bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo+bestaudio/best");
                cmd.add("--merge-output-format"); cmd.add("mp4");
                break;
            case ORIGINAL:
                String qualityFormat = "best".equals(quality) ? "best" : "best[height<=" + quality + "]/best";
                cmd.add("-f"); cmd.add(qualityFormat);
                break;
        }
        cmd.add("-o"); cmd.add(tmpl);
        cmd.add(url);
        return cmd;
    }

    /**
     * ID3 tags for MP3 (yt-dlp + ffmpeg/mutagen). Rules run at post_process so the
     * file name (output template) is not affected.
     */
    private static void addId3Options(List<String> cmd) {
        String w = "post_process:";
        cmd.add("--embed-metadata");
        cmd.add("--embed-thumbnail");
        cmd.add("--convert-thumbnails"); cmd.add("jpg");
        // artist: video artist, else uploader/channel
        cmd.add("--parse-metadata"); cmd.add(w + "%(artist,uploader,channel)s:%(meta_artist)s");
        // "Artista - Título" in the video title -> artist / title
        cmd.add("--parse-metadata"); cmd.add(w + "title:(?P<meta_artist>.+?) - (?P<meta_title>.+)");
        // album: playlist title (or the video's own album); track: playlist index
        cmd.add("--parse-metadata"); cmd.add(w + "%(playlist_title,album|)s:%(meta_album)s");
        cmd.add("--parse-metadata"); cmd.add(w + "%(playlist_index|)s:%(meta_track)s");
        // "Artista - Topic" (auto-generated YouTube Music channels) -> "Artista"
        cmd.add("--replace-in-metadata"); cmd.add(w + "meta_artist"); cmd.add(" - Topic$"); cmd.add("");
    }

    // --- Process execution ---

    /**
     * Runs yt-dlp. If the run fails while embedding/converting the cover art,
     * retries once without the cover so the download still succeeds.
     */
    public int runProcess(List<String> command) throws Exception {
        int code = runOnce(command);
        if (code != 0 && !cancelled && command.contains("--embed-thumbnail") && thumbnailFailed) {
            log("⚠️ No se pudo incrustar la carátula; reintentando sin carátula...");
            List<String> retry = new ArrayList<>(command);
            retry.remove("--embed-thumbnail");
            int i = retry.indexOf("--convert-thumbnails");
            if (i >= 0) { retry.remove(i + 1); retry.remove(i); }
            code = runOnce(retry);
        }
        return code;
    }

    private volatile boolean thumbnailFailed;
    private volatile File lastFile;

    /** Ultimo archivo guardado por yt-dlp (o null). */
    public File getLastFile() { return lastFile; }
    public void clearLastFile() { lastFile = null; }

    private static final java.util.regex.Pattern SAVED = java.util.regex.Pattern.compile(
            "^\\[(?:download|ExtractAudio)\\] Destination: (.+)$|^\\[Merger\\] Merging formats into \"(.+)\"$|^\\[download\\] (.+) has already been downloaded$");

    private void trackSaved(String line) {
        java.util.regex.Matcher m = SAVED.matcher(line.trim());
        if (!m.matches()) return;
        for (int i = 1; i <= 3; i++) if (m.group(i) != null) { lastFile = new File(m.group(i)); return; }
    }

    private int runOnce(List<String> command) throws Exception {
        cancelled = false;
        thumbnailFailed = false;
        log("▶ " + String.join(" ", command));

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(false);
        currentProcess = pb.start();
        final String[] lastStage = {""};

        // Drain stderr: show yt-dlp errors, note errors that mention the thumbnail
        Thread drainer = new Thread(() -> {
            try { BufferedReader e = new BufferedReader(new InputStreamReader(currentProcess.getErrorStream(), "UTF-8"));
                String l;
                while ((l = e.readLine()) != null) {
                    if (l.startsWith("ERROR")) log("❌ " + l);
                    if (l.contains("ERROR") && l.toLowerCase().contains("thumbnail")) thumbnailFailed = true;
                } } catch (IOException ex) {}
        });
        drainer.setDaemon(true);
        drainer.start();

        // Read stdout char-by-char
        InputStreamReader isr = new InputStreamReader(currentProcess.getInputStream(), "UTF-8");
        StringBuilder buf = new StringBuilder();
        int ch;
        while ((ch = isr.read()) != -1) {
            if (cancelled) break;
            if (ch == '\n' || ch == '\r') {
                String line = buf.toString(); buf.setLength(0);
                if (line.isEmpty()) continue;
                if (line.contains("[download]") && line.contains("%")) parseProgress(line);
                if (line.contains("[ExtractAudio]") || line.contains("[Merger]")) {
                    status("Convirtiendo...");
                }
                if (line.startsWith("[")) { lastStage[0] = line; trackSaved(line); }
                log(line);
            } else { buf.append((char) ch); }
        }
        if (buf.length() > 0) log(buf.toString());

        int code = currentProcess.waitFor();
        drainer.join(2000);
        // failed right after starting the cover-art step
        if (code != 0 && (lastStage[0].startsWith("[EmbedThumbnail]")
                || lastStage[0].startsWith("[ThumbnailsConvertor]"))) thumbnailFailed = true;
        return code;
    }

    public static boolean isLyricsTitle(String title) {
        String lower = title.toLowerCase();
        return lower.contains("lyrics") || lower.contains("lyric")
                || lower.contains("letra") || lower.contains("letras")
                || lower.contains("audio oficial") || lower.contains("official audio")
                || lower.contains("audio only") || lower.contains("solo audio");
    }

    // --- Helpers ---

    private void parseProgress(String line) {
        try {
            int pi = line.indexOf('%');
            if (pi > 0) {
                String sub = line.substring(0, pi).trim();
                int sp = sub.lastIndexOf(' ');
                if (sp >= 0) {
                    double pct = Double.parseDouble(sub.substring(sp + 1).trim());
                    if (listener != null) listener.onProgress(pct);
                }
            }
        } catch (NumberFormatException e) {}
    }

    private void log(String msg) {
        if (listener != null) listener.onLog(msg);
    }

    private void status(String msg) {
        if (listener != null) listener.onStatusChange(msg);
    }

    private boolean isWindows() {
        return System.getProperty("os.name").toLowerCase().contains("win");
    }

    private File getToolsDir() {
        File baseDir = getBaseDir();
        File td = new File(baseDir, "tools");
        if (!td.exists() && baseDir.getParentFile() != null)
            td = new File(baseDir.getParentFile(), "tools");
        if (!td.exists()) td = new File("tools");
        return td;
    }

    static File getBaseDir() {
        // 0. Packaged app (jpackage): launcher sets -Dytdownloader.home=<app folder>
        String home = System.getProperty("ytdownloader.home");
        if (home != null && !home.isEmpty()) {
            try { return new File(home).getCanonicalFile(); } catch (Exception e) { return new File(home); }
        }
        // 1. Try current working directory (where the BAT runs from)
        File cwd = new File(System.getProperty("user.dir"));
        if (new File(cwd, "config").exists() || new File(cwd, "tools").exists()) {
            return cwd;
        }

        // 2. Try JAR location
        try {
            File jarFile = new File(DownloadEngine.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
            File jarDir = jarFile.isFile() ? jarFile.getParentFile() : jarFile;

            // Check jar dir itself
            if (new File(jarDir, "config").exists()) return jarDir;

            // Check parent (jar is in target/, config is in project root)
            if (jarDir.getParentFile() != null && new File(jarDir.getParentFile(), "config").exists()) {
                return jarDir.getParentFile();
            }
        } catch (Exception e) { /* ignore */ }

        // 3. Fallback to cwd
        return cwd;
    }

    private File findFileRecursive(File dir, String name, int depth) {
        if (dir == null || !dir.isDirectory() || depth <= 0) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) if (f.isFile() && f.getName().equalsIgnoreCase(name)) return f;
        for (File f : files) if (f.isDirectory()) {
            File r = findFileRecursive(f, name, depth - 1);
            if (r != null) return r;
        }
        return null;
    }

    private String findInPath(String executable) {
        String cmd = isWindows() ? "where" : "which";
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd, executable);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String path = r.readLine();
            if (p.waitFor() == 0 && path != null && !path.isEmpty()) return path.trim();
        } catch (Exception e) {}
        return null;
    }
}
