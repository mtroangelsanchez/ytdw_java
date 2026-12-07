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
        public final String model; // puede ser null
        Device(String serial, State state, String raw, String model) { this.serial = serial; this.state = state; this.raw = raw; this.model = model; }
        public boolean selectable() { return state == State.DEVICE; }
        /** Nombre para mostrar y para prefijar el log: modelo (serial) o solo serial. */
        public String label() { return model == null ? serial : model + " (" + serial + ")"; }
        public String message() {
            switch (state) {
                case DEVICE: return "Listo";
                case UNAUTHORIZED: return "No autorizado: desbloquea el telefono y acepta 'Permitir depuración USB'";
                case OFFLINE: return "Sin conexion: desconecta y vuelve a conectar el cable";
                default: return "Estado: " + raw;
            }
        }
        @Override public String toString() { return label() + " - " + message(); }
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

    /** Solo los telefonos en estado "device" pueden recibir archivos. */
    public static List<Device> selectable(List<Device> all) {
        List<Device> r = new ArrayList<>();
        for (Device d : all) if (d.selectable()) r.add(d);
        return r;
    }

    /** Interpreta la salida de `adb devices -l`. */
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
            String model = null;
            for (int k = 2; k < p.length; k++) if (p[k].startsWith("model:") && p[k].length() > 6) model = p[k].substring(6).replace('_', ' ');
            list.add(new Device(p[0], st, p[1], model));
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
        return parseDevices(run(List.of("devices", "-l"), 30, null).out);
    }
    /** Resultado del envio a un telefono. */
    public static class DeviceResult {
        public final String label;
        public final int sent, total;
        public final String error; // null si todo fue bien
        DeviceResult(String label, int sent, int total, String error) { this.label = label; this.sent = sent; this.total = total; this.error = error; }
        public boolean ok() { return error == null && sent == total; }
        @Override public String toString() {
            return label + ": " + (ok() ? "OK (" + sent + "/" + total + ")" : "FALLO (" + sent + "/" + total + ")" + (error != null ? " - " + error : ""));
        }
    }

    /** true si la salida de adb indica que el telefono se desconecto o dejo de responder. */
    static boolean isDisconnected(String out) {
        if (out == null) return false;
        String s = out.toLowerCase();
        return s.contains("not found") || s.contains("offline") || s.contains("no devices") || s.contains("closed")
            || s.contains("protocol fault") || s.contains("unauthorized") || s.contains("device disconnected");
    }

    /**
     * Envia los archivos a /sdcard/Music/&lt;carpeta&gt; en todos los telefonos indicados (en paralelo, maximo 3 a la vez).
     * Un fallo en un telefono no detiene a los demas. Bloquea hasta terminar; llamar fuera del hilo de Swing.
     */
    public List<DeviceResult> pushAll(List<Device> devices, String folderName, List<File> files, Consumer<String> log,
                    Consumer<Integer> progressPercent, java.util.function.BooleanSupplier cancelled) throws Exception {
        if (!isAvailable()) throw new IOException("No se encontro adb.exe (tools\\adb.exe ni en el PATH).");
        String remoteDir = REMOTE_MUSIC + sanitizeFolderName(folderName);
        int total = Math.max(1, devices.size() * files.size());
        java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(Math.max(1, Math.min(3, devices.size())));
        List<java.util.concurrent.Future<DeviceResult>> futures = new ArrayList<>();
        try {
            for (Device d : devices) {
                futures.add(pool.submit(() -> pushOne(d, remoteDir, files, log, () -> {
                    if (progressPercent != null) progressPercent.accept(done.incrementAndGet() * 100 / total);
                }, cancelled)));
            }
            List<DeviceResult> results = new ArrayList<>();
            for (int k = 0; k < futures.size(); k++) {
                try { results.add(futures.get(k).get()); }
                catch (java.util.concurrent.ExecutionException ex) {
                    results.add(new DeviceResult(devices.get(k).label(), 0, files.size(), String.valueOf(ex.getCause())));
                }
            }
            return results;
        } finally { pool.shutdown(); }
    }

    private DeviceResult pushOne(Device d, String remoteDir, List<File> files, Consumer<String> log, Runnable fileDone,
                                 java.util.function.BooleanSupplier cancelled) {
        String tag = "[" + d.label() + "] ";
        String serial = d.serial;
        int ok = 0, n = files.size();
        if (!serial.matches("[A-Za-z0-9._:\\-]+")) return new DeviceResult(d.label(), 0, n, "serial invalido");
        try {
            log.accept(tag + "creando " + remoteDir);
            Result mk = run(List.of("-s", serial, "shell", "mkdir", "-p", shQuote(remoteDir)), 30, null);
            if (mk.code != 0) {
                String msg = isDisconnected(mk.out) ? "telefono desconectado" : "no se pudo crear la carpeta: " + mk.out.trim();
                log.accept(tag + msg);
                return new DeviceResult(d.label(), 0, n, msg);
            }
            for (int k = 0; k < n; k++) {
                File f = files.get(k);
                if (cancelled != null && cancelled.getAsBoolean()) { log.accept(tag + "envio cancelado."); return new DeviceResult(d.label(), ok, n, "cancelado"); }
                log.accept(tag + "enviando " + f.getName() + " (" + (k + 1) + "/" + n + ")");
                Result r = run(List.of("-s", serial, "push", f.getAbsolutePath(), remoteDir + "/"), 3600, null);
                if (r.code == 0) {
                    ok++;
                    scan(serial, remoteDir + "/" + f.getName());
                    log.accept(tag + "OK " + f.getName());
                    fileDone.run();
                } else if (isDisconnected(r.out)) {
                    log.accept(tag + "telefono desconectado durante el envio; se omiten los archivos restantes.");
                    for (int m = k; m < n; m++) fileDone.run();
                    return new DeviceResult(d.label(), ok, n, "telefono desconectado");
                } else {
                    log.accept(tag + "error al enviar " + f.getName() + ": " + r.out.trim());
                    fileDone.run();
                }
            }
            return new DeviceResult(d.label(), ok, n, ok == n ? null : (n - ok) + " archivo(s) con error");
        } catch (Exception ex) {
            log.accept(tag + "error: " + ex.getMessage());
            return new DeviceResult(d.label(), ok, n, ex.getMessage());
        }
    }
    /** Pide al telefono indexar el archivo para que los reproductores lo vean. Se ignoran los fallos. */
    private void scan(String serial, String remoteFile) {
        try {
            run(List.of("-s", serial, "shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
                    "-d", shQuote("file://" + remoteFile)), 30, null);
        } catch (Exception ignored) { }
    }
}
