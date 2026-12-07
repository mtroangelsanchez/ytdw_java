package com.ytdownloader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Envia archivos a un telefono Android por cable USB usando adb. */
public class AdbService {

    public static final String DEFAULT_FOLDER = "miplaylistytb";
    public static final String REMOTE_MUSIC = "/sdcard/Music/";

    public enum State { DEVICE, UNAUTHORIZED, OFFLINE, OTHER }

    public static class Device {
        public final String serial;
        public final State state;
        public final String raw;
        Device(String serial, State state, String raw) { this.serial = serial; this.state = state; this.raw = raw; }
        public String message() {
            switch (state) {
                case DEVICE: return "Listo";
                case UNAUTHORIZED: return "No autorizado: desbloquea el telefono y acepta 'Permitir depuración USB'";
                case OFFLINE: return "Sin conexion: desconecta y vuelve a conectar el cable";
                default: return "Estado: " + raw;
            }
        }
        @Override public String toString() { return serial + " - " + message(); }
    }

    public static final String HELP_NO_DEVICES =
        "No se detecto ningun telefono. Activa 'Depuración USB' en Opciones de desarrollador, conecta el cable "
        + "(modo Transferencia de archivos) y acepta el aviso 'Permitir depuración USB' en el telefono.";

    private final File adbFile;

    public AdbService() { this.adbFile = locateAdb(); }

    /** Ruta de adb.exe (tools\ junto a la app) o null si se resuelve por PATH / no existe. */
    private static File locateAdb() {
        String exe = System.getProperty("os.name").toLowerCase().contains("win") ? "adb.exe" : "adb";
        File base = DownloadEngine.getBaseDir();
        File[] candidates = {
            new File(new File(base, "tools"), exe),
            base.getParentFile() != null ? new File(new File(base.getParentFile(), "tools"), exe) : null,
            new File(new File("tools"), exe)
        };
        for (File c : candidates) if (c != null && c.isFile()) return c.getAbsoluteFile();
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(File.pathSeparator)) {
                if (dir.isEmpty()) continue;
                File f = new File(dir.replace("\"", ""), exe);
                if (f.isFile()) return f;
            }
        }
        return null;
    }

    public boolean isAvailable() { return adbFile != null; }
    public String adbPath() { return adbFile == null ? null : adbFile.getAbsolutePath(); }

    // ---------- utilidades puras (probables sin telefono) ----------

    /** Deja solo letras, numeros, espacio, '_', '-' y '.'; sin '..' ni puntos/espacios en los extremos. */
    public static String sanitizeFolderName(String name) {
        if (name == null) return DEFAULT_FOLDER;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); ) {
            int cp = name.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetterOrDigit(cp) || cp == ' ' || cp == '_' || cp == '-' || cp == '.') sb.appendCodePoint(cp);
        }
        String s = sb.toString().replaceAll("\\.{2,}", ".").replaceAll("\\s{2,}", " ");
        s = s.replaceAll("^[.\\s]+|[.\\s]+$", "");
        return s.isEmpty() ? DEFAULT_FOLDER : s;
    }

    /** Comillas simples para el shell remoto de Android. */
    static String shQuote(String s) { return "'" + s.replace("'", "'\\''") + "'"; }

    /** Interpreta la salida de `adb devices`. */
    public static List<Device> parseDevices(String output) {
        List<Device> list = new ArrayList<>();
        if (output == null) return list;
        for (String line : output.split("\\r?\\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("List of devices") || line.startsWith("*")) continue;
            String[] p = line.split("\\s+");
            if (p.length < 2 || !p[0].matches("[A-Za-z0-9._:\\-]+")) continue;
            State st;
            switch (p[1]) {
                case "device": st = State.DEVICE; break;
                case "unauthorized": st = State.UNAUTHORIZED; break;
                case "offline": st = State.OFFLINE; break;
                default: st = State.OTHER;
            }
            list.add(new Device(p[0], st, p[1]));
        }
        return list;
    }

    // ---------- ejecucion ----------

    private static class Result { int code; String out; }

    private Result run(List<String> args, int timeoutSec, Consumer<String> onLine) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add(adbFile != null ? adbFile.getAbsolutePath() : "adb");
        cmd.addAll(args);
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        Process p = pb.start();
        p.getOutputStream().close();
        StringBuilder sb = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String l;
                while ((l = r.readLine()) != null) { sb.append(l).append('\n'); if (onLine != null) onLine.accept(l); }
            } catch (IOException ignored) { }
        });
        reader.setDaemon(true);
        reader.start();
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) { p.destroyForcibly(); reader.join(2000); throw new IOException("adb tardo demasiado (timeout)"); }
        reader.join(2000);
        Result r = new Result(); r.code = p.exitValue(); r.out = sb.toString();
        return r;
    }

    public String version() throws Exception { return run(List.of("version"), 15, null).out.trim(); }

    public List<Device> listDevices() throws Exception {
        if (!isAvailable()) throw new IOException("No se encontro adb.exe (tools\\adb.exe ni en el PATH).");
        return parseDevices(run(List.of("devices"), 30, null).out);
    }

    /**
     * Envia los archivos a /sdcard/Music/&lt;carpeta&gt; en cada serial. Devuelve la cantidad de archivos enviados con exito
     * (sumando todos los telefonos).
     */
    public int push(List<String> serials, String folderName, List<File> files, Consumer<String> log,
                    Consumer<Integer> progressPercent, java.util.function.BooleanSupplier cancelled) throws Exception {
        if (!isAvailable()) throw new IOException("No se encontro adb.exe (tools\\adb.exe ni en el PATH).");
        String folder = sanitizeFolderName(folderName);
        String remoteDir = REMOTE_MUSIC + folder;
        int total = Math.max(1, serials.size() * files.size()), done = 0, ok = 0;
        for (String serial : serials) {
            if (!serial.matches("[A-Za-z0-9._:\\-]+")) { log.accept("Serial invalido omitido: " + serial); done += files.size(); continue; }
            log.accept("Telefono " + serial + ": creando " + remoteDir);
            Result mk = run(List.of("-s", serial, "shell", "mkdir", "-p", shQuote(remoteDir)), 30, null);
            if (mk.code != 0) { log.accept("No se pudo crear la carpeta: " + mk.out.trim()); done += files.size(); continue; }
            for (File f : files) {
                if (cancelled != null && cancelled.getAsBoolean()) { log.accept("Envio cancelado."); return ok; }
                log.accept("Enviando " + f.getName() + " ...");
                Result r = run(List.of("-s", serial, "push", f.getAbsolutePath(), remoteDir + "/"), 3600, null);
                if (r.code == 0) {
                    ok++;
                    scan(serial, remoteDir + "/" + f.getName());
                } else {
                    log.accept("Error al enviar " + f.getName() + ": " + r.out.trim());
                }
                done++;
                if (progressPercent != null) progressPercent.accept(done * 100 / total);
            }
        }
        return ok;
    }

    /** Pide al telefono indexar el archivo para que los reproductores lo vean. Se ignoran los fallos. */
    private void scan(String serial, String remoteFile) {
        try {
            run(List.of("-s", serial, "shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
                    "-d", shQuote("file://" + remoteFile)), 30, null);
        } catch (Exception ignored) { }
    }
}
