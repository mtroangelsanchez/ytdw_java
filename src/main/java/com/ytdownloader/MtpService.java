package com.ytdownloader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Modo de respaldo MTP: envia archivos a telefonos Android que solo tienen "Transferencia de archivos"
 * (sin depuracion USB). Usa Windows Shell (Shell.Application, igual que el Explorador) mediante PowerShell
 * y el script mtp.ps1 empaquetado. Los datos del usuario (carpeta, rutas) viajan en un archivo UTF-8,
 * nunca en una linea de comandos.
 */
public class MtpService {

    public static final String NOTE_NO_SCAN =
        "MTP no permite indexar los archivos: el reproductor puede tardar en mostrar las canciones "
        + "(abre la carpeta Music en el telefono o reinicialo si no aparecen).";

    public static class Device {
        public final String name;
        public final String shellPath;
        Device(String name, String shellPath) { this.name = name; this.shellPath = shellPath; }
        public String label() { return "[MTP] " + name; }
        @Override public String toString() { return label() + " - Listo (desbloqueado, modo Transferencia de archivos)"; }
    }

    public boolean isAvailable() { return System.getProperty("os.name").toLowerCase().contains("win"); }

    // ---------- utilidades puras ----------

    /** Interpreta las lineas "DEV|nombre|ruta" de mtp.ps1. */
    static List<Device> parseDevices(String output) {
        List<Device> list = new ArrayList<>();
        if (output == null) return list;
        for (String line : output.split("\\r?\\n")) {
            if (!line.startsWith("DEV|")) continue;
            String[] p = line.split("\\|", 3);
            if (p.length == 3 && !p[1].isBlank() && !p[2].isBlank()) list.add(new Device(p[1].trim(), p[2].trim()));
        }
        return list;
    }

    private static String norm(String s) { return s == null ? "" : s.toLowerCase().replaceAll("[^a-z0-9]", ""); }

    /** true si este dispositivo MTP es el mismo telefono que uno ADB (el serial ADB aparece en la ruta USB, o coincide el modelo). */
    public static boolean sameAs(Device mtp, AdbService.Device adb) {
        String path = mtp.shellPath.toLowerCase();
        if (adb.serial.length() >= 6 && path.contains(adb.serial.toLowerCase())) return true;
        String m = norm(adb.model), n = norm(mtp.name);
        return m.length() >= 4 && !n.isEmpty() && (n.equals(m) || n.contains(m) || m.contains(n));
    }

    /** MTP que no estan ya cubiertos por un telefono ADB (se prefiere ADB). */
    public static List<Device> withoutAdbDuplicates(List<Device> mtp, List<AdbService.Device> adb) {
        List<Device> r = new ArrayList<>();
        for (Device d : mtp) {
            boolean dup = false;
            for (AdbService.Device a : adb) if (sameAs(d, a)) { dup = true; break; }
            if (!dup) r.add(d);
        }
        return r;
    }

    // ---------- ejecucion ----------

    private Path extractScript() throws IOException {
        Path f = Files.createTempFile("ytd_mtp_", ".ps1");
        try (InputStream in = MtpService.class.getResourceAsStream("/mtp.ps1")) {
            if (in == null) throw new IOException("falta el recurso mtp.ps1");
            byte[] body = in.readAllBytes();
            try (OutputStream out = Files.newOutputStream(f)) {
                out.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}); // BOM: PowerShell 5.1 lee UTF-8
                out.write(body);
            }
        }
        return f;
    }

    private ProcessBuilder psCommand(Path script, String... extra) {
        List<String> cmd = new ArrayList<>(List.of("powershell.exe", "-NoProfile", "-NonInteractive",
            "-ExecutionPolicy", "Bypass", "-File", script.toString()));
        cmd.addAll(Arrays.asList(extra));
        return new ProcessBuilder(cmd).redirectErrorStream(true);
    }

    /** Lista los dispositivos portatiles (MTP) visibles en "Este equipo". Devuelve tambien la salida cruda en raw[0] si raw != null. */
    public List<Device> listDevices(String[] raw) throws Exception {
        if (!isAvailable()) return new ArrayList<>();
        Path script = extractScript();
        try {
            Process p = psCommand(script, "-Mode", "list").start();
            p.getOutputStream().close();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); throw new IOException("PowerShell tardo demasiado al listar dispositivos MTP"); }
            if (raw != null) raw[0] = out.trim();
            return parseDevices(out);
        } finally { Files.deleteIfExists(script); }
    }

    public List<Device> listDevices() throws Exception { return listDevices(null); }

    /** Envia los archivos a Music/&lt;carpeta&gt; del telefono MTP. Bloquea hasta terminar; llamar fuera del hilo de Swing. */
    public AdbService.DeviceResult sendTo(Device d, String folderName, List<File> files, Consumer<String> log,
                                          Runnable fileDone, BooleanSupplier cancelled) {
        String tag = "[MTP " + d.name + "] ";
        int n = files.size(), ok = 0, skipped = 0, failed = 0;
        String folder = AdbService.sanitizeFolderName(folderName);
        Path script = null, req = null;
        try {
            script = extractScript();
            req = Files.createTempFile("ytd_mtp_req_", ".txt");
            List<String> lines = new ArrayList<>();
            lines.add(d.shellPath); lines.add(folder);
            for (File f : files) lines.add(f.getAbsolutePath());
            Files.write(req, lines, StandardCharsets.UTF_8);
            log.accept(tag + "modo MTP: el telefono debe estar desbloqueado; es mas lento que ADB y no hay progreso exacto por archivo.");
            Process p = psCommand(script, "-Mode", "send", "-Request", req.toString()).start();
            p.getOutputStream().close();
            String fatal = null;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (cancelled != null && cancelled.getAsBoolean()) { p.destroyForcibly(); log.accept(tag + "envio cancelado."); return new AdbService.DeviceResult(d.label(), ok + skipped, n, "cancelado"); }
                    String[] s = line.split("\\|", 4);
                    switch (s[0]) {
                        case "LOG": if (s.length > 1) log.accept(tag + line.substring(4)); break;
                        case "FATAL": fatal = s.length > 1 ? line.substring(6) : "error"; log.accept(tag + "error: " + fatal); break;
                        case "FILE":
                            if (s.length < 3) break;
                            switch (s[1]) {
                                case "OK": ok++; log.accept(tag + "OK " + s[2]); break;
                                case "SKIP": skipped++; log.accept(tag + "omitido (ya existe): " + s[2]); break;
                                case "TIMEOUT": failed++; log.accept(tag + "tiempo agotado esperando " + s[2] + " (no se confirmo la copia)"); break;
                                default: failed++; log.accept(tag + "error en " + s[2] + (s.length > 3 ? ": " + s[3] : "")); break;
                            }
                            fileDone.run();
                            break;
                        default: break;
                    }
                }
            }
            p.waitFor(30, TimeUnit.SECONDS);
            log.accept(tag + NOTE_NO_SCAN);
            if (fatal != null && ok + skipped + failed == 0) return new AdbService.DeviceResult(d.label(), 0, n, fatal);
            int done = ok + skipped;
            for (int k = ok + skipped + failed; k < n; k++) fileDone.run();
            String err = done == n ? null : (n - done) + " archivo(s) con error/sin confirmar" + (fatal != null ? " - " + fatal : "");
            return new AdbService.DeviceResult(d.label(), done, n, err);
        } catch (Exception ex) {
            log.accept(tag + "error: " + ex.getMessage());
            return new AdbService.DeviceResult(d.label(), ok + skipped, n, ex.getMessage());
        } finally {
            try { if (script != null) Files.deleteIfExists(script); } catch (IOException ignored) { }
            try { if (req != null) Files.deleteIfExists(req); } catch (IOException ignored) { }
        }
    }
}
