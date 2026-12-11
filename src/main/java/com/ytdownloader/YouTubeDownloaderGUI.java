package com.ytdownloader;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.util.List;
import java.util.ArrayList;

public class YouTubeDownloaderGUI extends JFrame {

    private JTextField urlField;
    private JComboBox<String> formatCombo, qualityCombo, modeCombo;
    private JCheckBox lyricsCheckBox, subfolderCheckBox, id3CheckBox;
    private JTextField outputDirField;
    private JButton downloadBtn, browseBtn, cancelBtn, openFolderBtn;
    private JLabel qualityLabel;

    private JButton loginBtn, logoutBtn, fetchHistoryBtn, downloadHistoryBtn, uploadDriveBtn;
    private JButton loadPlaylistsBtn, selectAllBtn;
    private JComboBox<String> historySourceCombo, browserCombo;
    private JSpinner maxVideosSpinner;
    private JCheckBox autoDownloadCheckBox;
    private JList<String> historyList;
    private DefaultListModel<String> historyListModel;
    private List<String[]> historyVideos = new ArrayList<>();
    private List<YouTubeHistoryService.PlaylistInfo> userPlaylists = new ArrayList<>();

    private JTextArea logArea;
    private JProgressBar progressBar;
    private JLabel statusLabel;

    private final DownloadEngine engine = new DownloadEngine();
    private GoogleAuthService authService;
    private YouTubeHistoryService historyService;
    private GoogleDriveService driveService;

    private static final String[] QUALITY_OPTIONS = {
        "2160p (4K)", "1440p (2K)", "1080p (Full HD)", "720p (HD)", "480p", "360p", "Mejor disponible"
    };
    private static final String[] QUALITY_CODES = {
        "2160", "1440", "1080", "720", "480", "360", "best"
    };

    public YouTubeDownloaderGUI() {
        setTitle("YouTube Playlist Downloader v2.0");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(800, 700);
        setMinimumSize(new Dimension(700, 600));
        setLocationRelativeTo(null);

        File baseDir = DownloadEngine.getBaseDir();
        authService = new GoogleAuthService(baseDir);

        engine.setListener(new DownloadEngine.DownloadListener() {
            public void onLog(String msg) { log(msg); }
            public void onProgress(double pct) {
                SwingUtilities.invokeLater(() -> {
                    progressBar.setIndeterminate(false);
                    progressBar.setValue((int) pct);
                    progressBar.setString(String.format("%.1f%%", pct));
                });
            }
            public void onStatusChange(String s) {
                SwingUtilities.invokeLater(() -> statusLabel.setText(s));
            }
            public void onComplete(int code) {}
        });

        initComponents();
    }

    private void initComponents() {
        JPanel main = new JPanel(new BorderLayout(5, 5));
        main.setBorder(new EmptyBorder(10, 10, 10, 10));

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Descargar URL", buildDownloadTab());
        tabs.addTab("Cuenta Google", buildGoogleTab());
        tabs.addTab("Enviar al teléfono", buildPhoneTab());
        main.add(tabs, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(5, 5));
        logArea = new JTextArea(10, 0);
        logArea.setEditable(false);
        logArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        JScrollPane scroll = new JScrollPane(logArea);
        scroll.setBorder(BorderFactory.createTitledBorder("Log"));
        bottom.add(scroll, BorderLayout.CENTER);

        JPanel prog = new JPanel(new BorderLayout(5, 0));
        prog.setBorder(new EmptyBorder(5, 0, 0, 0));
        statusLabel = new JLabel("Listo");
        progressBar = new JProgressBar();
        progressBar.setStringPainted(true);
        progressBar.setString("");
        prog.add(statusLabel, BorderLayout.WEST);
        prog.add(progressBar, BorderLayout.CENTER);
        bottom.add(prog, BorderLayout.SOUTH);

        main.add(bottom, BorderLayout.SOUTH);
        setContentPane(main);
        setIconImages(Theme.appIcons());
        decorate(tabs);

        // Restore session after all UI is built
        if (authService.hasStoredTokens()) {
            try { authService.authorize(); onLoginSuccess(); } catch (Exception ex) { /* ignore */ }
        }
    }

    /** Iconos SVG en botones y pestañas (los textos ya no llevan emojis). */
    private void decorate(JTabbedPane tabs) {
        tabs.setIconAt(0, Theme.icon("download"));
        tabs.setIconAt(1, Theme.icon("login"));
        tabs.setIconAt(2, Theme.icon("phone"));
        downloadBtn.setIcon(Theme.icon("download"));
        cancelBtn.setIcon(Theme.icon("stop"));
        browseBtn.setIcon(Theme.icon("folder"));
        browseBtn.setText("");
        loginBtn.setIcon(Theme.icon("login"));
        logoutBtn.setIcon(Theme.icon("logout"));
        loadPlaylistsBtn.setIcon(Theme.icon("list"));
        fetchHistoryBtn.setIcon(Theme.icon("search"));
        selectAllBtn.setIcon(Theme.icon("check"));
        downloadHistoryBtn.setIcon(Theme.icon("download"));
        uploadDriveBtn.setIcon(Theme.icon("cloud"));
        phoneDetectBtn.setIcon(Theme.icon("refresh"));
        phoneSelectAllBtn.setIcon(Theme.icon("check"));
        phoneChooseBtn.setIcon(Theme.icon("folder"));
        phoneSendBtn.setIcon(Theme.icon("send"));
        downloadBtn.setToolTipText("Iniciar la descarga");
        cancelBtn.setToolTipText("Cancelar la descarga en curso");
        browseBtn.setToolTipText("Elegir carpeta de destino");
        openFolderBtn.setIcon(Theme.icon("folder"));
        openFolderBtn.setToolTipText("Abrir la carpeta de descargas");
        phoneDetectBtn.setToolTipText("Buscar teléfonos Android conectados por USB");
        phoneSendBtn.setToolTipText("Enviar los archivos a los teléfonos seleccionados");
    }
    // ================= Enviar al telefono (ADB) =================
    private final AdbService adb = new AdbService();
    private JPanel phoneListPanel;
    private final List<JCheckBox> phoneChecks = new ArrayList<>();
    private final MtpService mtp = new MtpService();
    /** AdbService.Device o MtpService.Device */
    private final List<Object> phoneDevices = new ArrayList<>();
    private static boolean phoneSelectable(Object d) { return !(d instanceof AdbService.Device) || ((AdbService.Device) d).selectable(); }
    private JButton phoneSelectAllBtn;
    private JTextField phoneFolderField;
    private JRadioButton srcDownloadsRadio, srcFilesRadio;
    private JLabel phoneFilesLabel;
    private JButton phoneDetectBtn, phoneChooseBtn, phoneSendBtn;
    private List<File> phoneChosenFiles = new ArrayList<>();

    private static final String[] MEDIA_EXT = {"mp3","m4a","aac","opus","ogg","wav","flac","wma","mp4","mkv","webm","mov","3gp"};

    private static boolean isMediaFile(File f) {
        String n = f.getName().toLowerCase();
        for (String e : MEDIA_EXT) if (n.endsWith("." + e)) return true;
        return false;
    }

    private JPanel buildPhoneTab() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(new EmptyBorder(10, 10, 10, 10));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 5, 5, 5);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0; g.weightx = 0;
        p.add(new JLabel("Teléfono:"), g);
        phoneListPanel = new JPanel();
        phoneListPanel.setLayout(new BoxLayout(phoneListPanel, BoxLayout.Y_AXIS));
        phoneListPanel.add(new JLabel("(pulsa Detectar)"));
        JScrollPane phoneScroll = new JScrollPane(phoneListPanel);
        phoneScroll.setPreferredSize(new Dimension(300, 90));
        g.gridx = 1; g.weightx = 1;
        p.add(phoneScroll, g);
        JPanel detectBtns = new JPanel(new GridLayout(2, 1, 0, 3));
        phoneDetectBtn = new JButton("Detectar");
        phoneDetectBtn.addActionListener(e -> detectPhones());
        phoneSelectAllBtn = new JButton("Seleccionar todos");
        phoneSelectAllBtn.addActionListener(e -> { for (JCheckBox c : phoneChecks) if (c.isEnabled()) c.setSelected(true); });
        detectBtns.add(phoneDetectBtn); detectBtns.add(phoneSelectAllBtn);
        g.gridx = 2; g.weightx = 0;
        p.add(detectBtns, g);

        g.gridx = 0; g.gridy = 1;
        p.add(new JLabel("Carpeta destino:"), g);
        phoneFolderField = new JTextField(AdbService.DEFAULT_FOLDER);
        g.gridx = 1; g.weightx = 1;
        p.add(phoneFolderField, g);
        g.gridx = 2; g.weightx = 0;
        p.add(new JLabel("(en /sdcard/Music/)"), g);

        srcDownloadsRadio = new JRadioButton("Carpeta de descargas de la app", true);
        srcFilesRadio = new JRadioButton("Elegir archivos...");
        ButtonGroup bg = new ButtonGroup();
        bg.add(srcDownloadsRadio); bg.add(srcFilesRadio);
        g.gridx = 0; g.gridy = 2; g.gridwidth = 3; g.weightx = 1;
        p.add(srcDownloadsRadio, g);
        JPanel filesRow = new JPanel(new BorderLayout(5, 0));
        filesRow.add(srcFilesRadio, BorderLayout.WEST);
        phoneFilesLabel = new JLabel("(ninguno)");
        filesRow.add(phoneFilesLabel, BorderLayout.CENTER);
        phoneChooseBtn = new JButton("Examinar...");
        phoneChooseBtn.addActionListener(e -> choosePhoneFiles());
        filesRow.add(phoneChooseBtn, BorderLayout.EAST);
        g.gridy = 3;
        p.add(filesRow, g);

        phoneSendBtn = new JButton("Enviar al teléfono");
        phoneSendBtn.addActionListener(e -> sendToPhone());
        g.gridy = 4; g.fill = GridBagConstraints.NONE; g.anchor = GridBagConstraints.WEST;
        p.add(phoneSendBtn, g);

        JTextArea help = new JTextArea(AdbService.HELP_NO_DEVICES + "\nSolo se envian los archivos elegidos; no se envian credenciales ni datos de tu cuenta Google.");
        help.setEditable(false); help.setLineWrap(true); help.setWrapStyleWord(true); help.setOpaque(false);
        g.gridy = 5; g.weighty = 1; g.fill = GridBagConstraints.HORIZONTAL; g.anchor = GridBagConstraints.NORTHWEST;
        p.add(help, g);
        return p;
    }

    private void choosePhoneFiles() {
        JFileChooser c = new JFileChooser(outputDirField.getText());
        c.setMultiSelectionEnabled(true);
        c.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Audio/Video", MEDIA_EXT));
        if (c.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            phoneChosenFiles = new ArrayList<>(java.util.Arrays.asList(c.getSelectedFiles()));
            phoneFilesLabel.setText(phoneChosenFiles.size() + " archivo(s)");
            srcFilesRadio.setSelected(true);
        }
    }

    private void detectPhones() {
        phoneDetectBtn.setEnabled(false);
        new Thread(() -> {
            try {
                List<AdbService.Device> adbDevs = new ArrayList<>();
                try { adbDevs = adb.listDevices(this::log); }
                catch (Exception ex) { log("❌ ADB: " + ex.getMessage()); }
                List<MtpService.Device> mtpDevs = new ArrayList<>();
                try {
                    String[] raw = new String[1];
                    mtpDevs = MtpService.withoutAdbDuplicates(mtp.listDevices(raw), adbDevs);
                    if (raw[0] != null && !raw[0].isEmpty()) log("MTP (Este equipo):\n" + raw[0]);
                } catch (Exception ex) { log("❌ MTP: " + ex.getMessage()); }
                List<Object> devs = new ArrayList<>(adbDevs);
                devs.addAll(mtpDevs);
                SwingUtilities.invokeLater(() -> showPhones(devs));
                if (devs.isEmpty()) log("📱 " + AdbService.HELP_NO_DEVICES);
                for (Object d : devs) log("📱 " + d);
            } finally {
                SwingUtilities.invokeLater(() -> phoneDetectBtn.setEnabled(true));
            }
        }, "adb-detect").start();
    }

    private void showPhones(List<Object> devs) {
        phoneListPanel.removeAll(); phoneChecks.clear(); phoneDevices.clear();
        if (devs.isEmpty()) phoneListPanel.add(new JLabel("(ningún teléfono detectado)"));
        for (Object d : devs) {
            JCheckBox cb = new JCheckBox(d.toString(), phoneSelectable(d));
            cb.setEnabled(phoneSelectable(d));
            phoneChecks.add(cb); phoneDevices.add(d); phoneListPanel.add(cb);
        }
        phoneListPanel.revalidate(); phoneListPanel.repaint();
    }

    private void collectMedia(File dir, List<File> out) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) collectMedia(f, out);
            else if (isMediaFile(f)) out.add(f);
        }
    }

    private void sendToPhone() {
        if (phoneDevices.isEmpty()) { log("📱 Pulsa 'Detectar' primero. " + AdbService.HELP_NO_DEVICES); return; }
        final List<AdbService.Device> selected = new ArrayList<>();
        final List<MtpService.Device> selectedMtp = new ArrayList<>();
        for (int i = 0; i < phoneDevices.size(); i++) {
            Object d = phoneDevices.get(i);
            if (!phoneChecks.get(i).isSelected() || !phoneSelectable(d)) continue;
            if (d instanceof AdbService.Device) selected.add((AdbService.Device) d); else selectedMtp.add((MtpService.Device) d);
        }
        final int totalPhones = selected.size() + selectedMtp.size();
        if (totalPhones == 0) { log("📱 Marca al menos un teléfono listo (los no autorizados o sin conexión no se pueden elegir)."); return; }
        final List<File> files = new ArrayList<>();
        if (srcFilesRadio.isSelected()) files.addAll(phoneChosenFiles);
        else collectMedia(new File(outputDirField.getText().trim()), files);
        if (files.isEmpty()) { log("📱 No hay archivos de audio/video para enviar."); return; }
        final String folder = AdbService.sanitizeFolderName(phoneFolderField.getText());
        phoneFolderField.setText(folder);
        phoneSendBtn.setEnabled(false); phoneDetectBtn.setEnabled(false); phoneSelectAllBtn.setEnabled(false);
        progressBar.setIndeterminate(false); progressBar.setValue(0); progressBar.setString("0%");
        new Thread(() -> {
            try {
                log("📱 Enviando " + files.size() + " archivo(s) a " + totalPhones + " teléfono(s), carpeta Music/" + folder);
                final java.util.concurrent.atomic.AtomicInteger doneMtp = new java.util.concurrent.atomic.AtomicInteger();
                final int totalMtp = Math.max(1, selectedMtp.size() * files.size());
                List<AdbService.DeviceResult> res = new ArrayList<>();
                java.util.concurrent.ExecutorService mtpPool = java.util.concurrent.Executors.newSingleThreadExecutor();
                java.util.concurrent.Future<List<AdbService.DeviceResult>> mtpFuture = mtpPool.submit(() -> {
                    List<AdbService.DeviceResult> r = new ArrayList<>();
                    for (MtpService.Device d : selectedMtp)
                        r.add(mtp.sendTo(d, folder, files, this::log, () -> {
                            if (selected.isEmpty()) { int pct = doneMtp.incrementAndGet() * 100 / totalMtp;
                                SwingUtilities.invokeLater(() -> { progressBar.setValue(pct); progressBar.setString(pct + "%"); }); }
                        }, () -> false));
                    return r;
                });
                try {
                    if (!selected.isEmpty())
                        res.addAll(adb.pushAll(selected, folder, files, this::log, pct -> SwingUtilities.invokeLater(() -> {
                            progressBar.setValue(pct); progressBar.setString(pct + "%"); }), () -> false));
                    res.addAll(mtpFuture.get());
                } finally { mtpPool.shutdown(); }
                log("📋 Resumen del envío:");
                int okCount = 0;
                for (AdbService.DeviceResult r : res) { if (r.ok()) okCount++; log((r.ok() ? "✅ " : "❌ ") + r); }
                log((okCount == res.size() ? "✅ " : "⚠️ ") + okCount + " de " + res.size() + " teléfono(s) completados en Music/" + folder);
            } catch (Exception ex) {
                log("❌ " + ex.getMessage());
            } finally {
                SwingUtilities.invokeLater(() -> { phoneSendBtn.setEnabled(true); phoneDetectBtn.setEnabled(true); phoneSelectAllBtn.setEnabled(true); });
            }
        }, "adb-send").start();
    }

    private JPanel buildDownloadTab() {
        JPanel p = new JPanel(new BorderLayout(5, 5));
        p.setBorder(new EmptyBorder(5, 5, 5, 5));
        JPanel top = new JPanel(new GridBagLayout());
        top.setBorder(BorderFactory.createTitledBorder("Configuración"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.fill = GridBagConstraints.HORIZONTAL;

        g.gridx=0; g.gridy=0; g.weightx=0; g.gridwidth=1;
        top.add(new JLabel("URL:"), g);
        g.gridx=1; g.weightx=1; g.gridwidth=2;
        urlField = new JTextField();
        urlField.addFocusListener(new FocusAdapter() { public void focusLost(FocusEvent e) { autoDetect(); }});
        top.add(urlField, g);

        g.gridx=0; g.gridy=1; g.weightx=0; g.gridwidth=1;
        top.add(new JLabel("Modo:"), g);
        g.gridx=1; g.weightx=0.3;
        modeCombo = new JComboBox<>(new String[]{"Playlist completa","Solo este video"});
        modeCombo.addActionListener(e -> updateVisibility());
        top.add(modeCombo, g);

        g.gridx=0; g.gridy=2;
        top.add(new JLabel("Formato:"), g);
        g.gridx=1;
        formatCombo = new JComboBox<>(new String[]{"MP3 (Solo Audio)","MP4 (Video)","Original (Sin convertir)"});
        formatCombo.setSelectedIndex(2);
        formatCombo.addActionListener(e -> updateVisibility());
        top.add(formatCombo, g);

        g.gridx=0; g.gridy=3;
        qualityLabel = new JLabel("Calidad:");
        top.add(qualityLabel, g);
        g.gridx=1;
        qualityCombo = new JComboBox<>(QUALITY_OPTIONS);
        qualityCombo.setSelectedIndex(2);
        top.add(qualityCombo, g);

        g.gridx=0; g.gridy=4; g.gridwidth=2;
        lyricsCheckBox = new JCheckBox("Auto-detectar lyrics/audio → MP3");
        lyricsCheckBox.setSelected(true);
        top.add(lyricsCheckBox, g);

        g.gridy=5;
        subfolderCheckBox = new JCheckBox("Crear subcarpeta por playlist/video");
        top.add(subfolderCheckBox, g);

        g.gridy=6;
        id3CheckBox = new JCheckBox("Etiquetar MP3 con ID3 (título, artista, álbum, carátula)");
        id3CheckBox.setSelected(true);
        top.add(id3CheckBox, g);

        g.gridx=0; g.gridy=7; g.gridwidth=1;
        top.add(new JLabel("Carpeta destino:"), g);
        g.gridx=1; g.weightx=1;
        outputDirField = new JTextField(getDefaultOutput());
        top.add(outputDirField, g);
        g.gridx=2; g.weightx=0;
        browseBtn = new JButton("...");
        browseBtn.setPreferredSize(new Dimension(40, 25));
        browseBtn.addActionListener(e -> browse());
        top.add(browseBtn, g);
        g.gridx=3;
        openFolderBtn = new JButton("Abrir carpeta");
        openFolderBtn.addActionListener(e -> openDownloadsFolder());
        top.add(openFolderBtn, g);

        p.add(top, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        cancelBtn = new JButton("Cancelar");
        cancelBtn.setEnabled(false);
        cancelBtn.addActionListener(e -> { engine.cancel(); log("⛔ Cancelado."); setUI(true); });
        downloadBtn = new JButton("Descargar");
        downloadBtn.addActionListener(e -> startDownload());
        btns.add(cancelBtn); btns.add(downloadBtn);
        p.add(btns, BorderLayout.SOUTH);

        updateVisibility();
        return p;
    }

    private JPanel buildGoogleTab() {
        JPanel p = new JPanel(new BorderLayout(5, 5));
        p.setBorder(new EmptyBorder(5, 5, 5, 5));

        // --- Top: Login + Load playlists ---
        JPanel login = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 3));
        login.setBorder(BorderFactory.createTitledBorder("Cuenta Google"));
        loginBtn = new JButton("Iniciar Sesión");
        loginBtn.addActionListener(e -> doLogin());
        logoutBtn = new JButton("Cerrar Sesión");
        logoutBtn.setEnabled(false);
        logoutBtn.addActionListener(e -> doLogout());
        loadPlaylistsBtn = new JButton("Cargar Playlists");
        loadPlaylistsBtn.setEnabled(false);
        loadPlaylistsBtn.addActionListener(e -> loadPlaylists());
        login.add(loginBtn); login.add(logoutBtn);
        login.add(Box.createHorizontalStrut(10));
        login.add(loadPlaylistsBtn);

        if (authService.hasStoredTokens()) {
            // Defer to after all UI is built
        }
        p.add(login, BorderLayout.NORTH);

        // --- Center ---
        JPanel center = new JPanel(new BorderLayout(5, 5));

        // Source controls
        JPanel srcPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 3));
        srcPanel.setBorder(BorderFactory.createTitledBorder("Fuente de Videos"));
        srcPanel.add(new JLabel("Fuente:"));
        historySourceCombo = new JComboBox<>(new String[]{
            "Historial de reproducción",
            "⭐ Videos que me gustan",
            "📺 Actividad reciente"
        });
        historySourceCombo.setSelectedIndex(0); // historial por defecto
        historySourceCombo.setPreferredSize(new Dimension(300, 25));
        srcPanel.add(historySourceCombo);
        srcPanel.add(new JLabel("  Máx:"));
        maxVideosSpinner = new JSpinner(new SpinnerNumberModel(50, 1, 500, 10));
        srcPanel.add(maxVideosSpinner);
        srcPanel.add(new JLabel("  Navegador:"));
        browserCombo = new JComboBox<>(new String[]{"edge", "chrome", "firefox", "brave", "opera", "vivaldi", "chromium"});
        browserCombo.setSelectedItem(detectDefaultBrowser());
        browserCombo.setToolTipText("Navegador del que yt-dlp leerá las cookies (se detectan los instalados)");
        srcPanel.add(browserCombo);
        fetchHistoryBtn = new JButton("Obtener Videos");
        fetchHistoryBtn.setEnabled(true); // history works without login via cookies
        fetchHistoryBtn.addActionListener(e -> fetchHistory());
        srcPanel.add(fetchHistoryBtn);
        center.add(srcPanel, BorderLayout.NORTH);

        // Video list
        historyListModel = new DefaultListModel<>();
        historyList = new JList<>(historyListModel);
        historyList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        historyList.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        JScrollPane ls = new JScrollPane(historyList);
        ls.setBorder(BorderFactory.createTitledBorder("Videos"));
        center.add(ls, BorderLayout.CENTER);

        // Action buttons
        JPanel acts = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 5));
        selectAllBtn = new JButton("Seleccionar Todos");
        selectAllBtn.addActionListener(e -> {
            if (historyListModel.size() > 0)
                historyList.setSelectionInterval(0, historyListModel.size() - 1);
        });
        acts.add(selectAllBtn);

        autoDownloadCheckBox = new JCheckBox("Descarga automática al obtener");
        autoDownloadCheckBox.setToolTipText("Descarga todos los videos automáticamente al cargarlos");
        acts.add(autoDownloadCheckBox);

        acts.add(Box.createHorizontalStrut(20));
        downloadHistoryBtn = new JButton("Descargar Seleccionados");
        downloadHistoryBtn.setEnabled(false);
        downloadHistoryBtn.addActionListener(e -> downloadHistory());
        acts.add(downloadHistoryBtn);

        uploadDriveBtn = new JButton("Subir a Drive");
        uploadDriveBtn.setEnabled(authService.isLoggedIn());
        uploadDriveBtn.addActionListener(e -> uploadDrive());
        acts.add(uploadDriveBtn);

        center.add(acts, BorderLayout.SOUTH);
        p.add(center, BorderLayout.CENTER);
        return p;
    }

    // === Google Auth ===
    private static final String CREDENTIALS_STEPS =
            "Para iniciar sesión necesitas un archivo de credenciales de Google (gratis, se hace una sola vez):\n\n"
            + "1. Entra a https://console.cloud.google.com e inicia sesión con tu cuenta de Google.\n"
            + "2. Crea un proyecto nuevo (o selecciona uno existente) en el selector de proyectos.\n"
            + "3. Menú 'APIs y servicios' > 'Biblioteca': habilita 'YouTube Data API v3' y 'Google Drive API'.\n"
            + "4. 'APIs y servicios' > 'Pantalla de consentimiento de OAuth': tipo 'Externo', completa nombre\n"
            + "    de la app y tu correo.\n"
            + "5. En 'Usuarios de prueba' (Test users) agrega TU propio correo de Gmail.\n"
            + "6. 'APIs y servicios' > 'Credenciales' > 'Crear credenciales' > 'ID de cliente de OAuth'\n"
            + "    y elige tipo de aplicación: 'Aplicación de escritorio'.\n"
            + "7. Descarga el JSON (botón 'Descargar JSON') y pulsa el botón de abajo para seleccionarlo.\n\n"
            + "Si Google muestra 'app no verificada' o 'acceso bloqueado': confirma que tu correo está en\n"
            + "'Usuarios de prueba', o pulsa 'Avanzado' > 'Ir a ... (no seguro)' si aparece.";

    /** Shows setup steps and lets the user pick the credentials JSON. Returns true if imported. */
    private boolean promptForCredentials() {
        JTextArea area = new JTextArea(CREDENTIALS_STEPS);
        area.setEditable(false); area.setOpaque(false);
        area.setFont(area.getFont().deriveFont(13f));
        Object[] options = {"📂 Seleccionar archivo JSON...", "Cancelar"};
        while (true) {
            int r = JOptionPane.showOptionDialog(this, area, "Configurar credenciales de Google",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, options, options[0]);
            if (r != 0) return false;
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle("Selecciona el JSON de credenciales descargado");
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Archivos JSON", "json"));
            File downloads = new File(System.getProperty("user.home"), "Downloads");
            if (downloads.isDirectory()) fc.setCurrentDirectory(downloads);
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) continue;
            try {
                authService.importCredentials(fc.getSelectedFile());
                log("✅ Credenciales guardadas en " + authService.getCredentialsTargetDir());
                return true;
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Archivo no válido", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void doLogin() {
        if (!authService.hasCredentialsFile() && !promptForCredentials()) {
            log("ℹ️ Inicio de sesión cancelado: faltan las credenciales de Google.");
            return;
        }
        new Thread(() -> {
            try {
                log("🔑 Abriendo navegador para autenticación...");
                log("ℹ️ Si Google dice 'app no verificada' o 'acceso bloqueado': agrega tu correo en 'Usuarios de prueba' o pulsa Avanzado > continuar.");
                authService.authorize();
                log("✅ ¡Sesión iniciada!");
                SwingUtilities.invokeLater(this::onLoginSuccess);
            } catch (Exception ex) {
                log("❌ Error: " + ex.getMessage());
            }
        }).start();
    }

    private void onLoginSuccess() {
        loginBtn.setText("Sesión activa"); loginBtn.setEnabled(false);
        logoutBtn.setEnabled(true); fetchHistoryBtn.setEnabled(true);
        uploadDriveBtn.setEnabled(true); loadPlaylistsBtn.setEnabled(true);
        historyService = new YouTubeHistoryService(authService);
        driveService = new GoogleDriveService(authService);
    }

    private void doLogout() {
        authService.logout();
        loginBtn.setText("Iniciar Sesión"); loginBtn.setEnabled(true);
        logoutBtn.setEnabled(false); fetchHistoryBtn.setEnabled(false);
        downloadHistoryBtn.setEnabled(false); uploadDriveBtn.setEnabled(false);
        loadPlaylistsBtn.setEnabled(false);
        historyListModel.clear(); historyVideos.clear(); userPlaylists.clear();
        historySourceCombo.removeAllItems();
        historySourceCombo.addItem("Historial de reproducción");
        historySourceCombo.addItem("⭐ Videos que me gustan");
        historySourceCombo.addItem("📺 Actividad reciente");
        historyService = null; driveService = null;
        log("👋 Sesión cerrada.");
    }

    private void loadPlaylists() {
        loadPlaylistsBtn.setEnabled(false);
        new Thread(() -> {
            try {
                log("📋 Cargando playlists de tu cuenta...");
                SwingUtilities.invokeLater(() -> { statusLabel.setText("Cargando playlists..."); progressBar.setIndeterminate(true); });
                userPlaylists = historyService.getUserPlaylists();
                SwingUtilities.invokeLater(() -> {
                    historySourceCombo.removeAllItems();
                    historySourceCombo.addItem("Historial de reproducción");
                    historySourceCombo.addItem("⭐ Videos que me gustan");
                    historySourceCombo.addItem("📺 Actividad reciente");
                    for (YouTubeHistoryService.PlaylistInfo pl : userPlaylists) {
                        if (!pl.title.startsWith("⭐")) { // skip duplicated likes
                            historySourceCombo.addItem("📁 " + pl.title + " (" + (pl.videoCount >= 0 ? pl.videoCount : "?") + ")");
                        }
                    }
                    historySourceCombo.setSelectedIndex(0); // default: likes
                    progressBar.setIndeterminate(false); statusLabel.setText("Listo");
                    loadPlaylistsBtn.setEnabled(true);
                });
                log("✅ " + userPlaylists.size() + " playlists cargadas.");
            } catch (Exception ex) {
                log("❌ Error cargando playlists: " + ex.getMessage());
                SwingUtilities.invokeLater(() -> { progressBar.setIndeterminate(false); loadPlaylistsBtn.setEnabled(true); });
            }
        }).start();
    }

    // === History ===
    private void fetchHistory() {
        fetchHistoryBtn.setEnabled(false);
        int max = (Integer) maxVideosSpinner.getValue();
        int sourceIdx = historySourceCombo.getSelectedIndex();

        new Thread(() -> {
            try {
                String sourceName = (String) historySourceCombo.getSelectedItem();
                log("🔍 Obteniendo videos de: " + sourceName);
                SwingUtilities.invokeLater(() -> { statusLabel.setText("Obteniendo..."); progressBar.setIndeterminate(true); });

                List<String[]> vids;
                if (sourceIdx == 0) {
                    // Watch history via yt-dlp (API doesn't support it)
                    log("🕐 Obteniendo historial de reproducción via yt-dlp...");
                    log("   (Usa cookies del navegador para acceder al historial)");
                    String ytDlp = engine.findYtDlp();
                    if (ytDlp == null) { throw new Exception("yt-dlp no encontrado"); }
                    vids = getWatchHistory(ytDlp, max);
                } else if (sourceIdx == 1) {
                    // Likes
                    if (historyService == null) throw new Exception("Inicia sesión con Google primero");
                    String plId = historyService.getLikedPlaylistId();
                    vids = historyService.getPlaylistVideos(plId, max);
                } else if (sourceIdx == 2) {
                    // Recent activity
                    if (historyService == null) throw new Exception("Inicia sesión con Google primero");
                    vids = historyService.getRecentActivity(max);
                } else {
                    // User playlist
                    if (historyService == null) throw new Exception("Inicia sesión con Google primero");
                    int playlistIdx = sourceIdx - 3;
                    // Skip the "likes" entry in userPlaylists if present
                    int actualIdx = 0;
                    int count = 0;
                    for (int i = 0; i < userPlaylists.size(); i++) {
                        if (!userPlaylists.get(i).title.startsWith("⭐")) {
                            if (count == playlistIdx) { actualIdx = i; break; }
                            count++;
                        }
                    }
                    String plId = userPlaylists.get(actualIdx).id;
                    log("📋 Playlist ID: " + plId);
                    vids = historyService.getPlaylistVideos(plId, max);
                }

                historyVideos = vids;
                SwingUtilities.invokeLater(() -> {
                    historyListModel.clear();
                    for (int i = 0; i < vids.size(); i++)
                        historyListModel.addElement((i + 1) + ". " + vids.get(i)[1]);
                    progressBar.setIndeterminate(false); statusLabel.setText("Listo");
                    fetchHistoryBtn.setEnabled(true);
                    downloadHistoryBtn.setEnabled(!vids.isEmpty());
                });
                log("✅ " + vids.size() + " videos encontrados.");

                // Auto-download if checkbox is checked
                if (autoDownloadCheckBox.isSelected() && !vids.isEmpty()) {
                    log("⚡ Descarga automática activada...");
                    SwingUtilities.invokeLater(() -> {
                        historyList.setSelectionInterval(0, historyListModel.size() - 1);
                    });
                    // Small delay to let UI update
                    Thread.sleep(300);
                    SwingUtilities.invokeLater(this::downloadHistory);
                }

            } catch (Exception ex) {
                log("❌ " + ex.getMessage());
                SwingUtilities.invokeLater(() -> { progressBar.setIndeterminate(false); fetchHistoryBtn.setEnabled(true); });
            }
        }).start();
    }

    private List<String[]> getWatchHistory(String ytDlpPath, int maxResults) throws Exception {
        List<String[]> videos = new ArrayList<>();

        // Approach 1: Try YouTube API with "HL" playlist (watch history)
        if (historyService != null) {
            try {
                log("   Intentando via YouTube API (playlist HL)...");
                videos = historyService.getPlaylistVideos("HL", maxResults);
                if (!videos.isEmpty()) {
                    log("   ✅ Obtenido via API.");
                    return videos;
                }
            } catch (Exception e) {
                log("   ⚠️ API no disponible para historial: " + e.getMessage());
            }
        }

        // Approach 2: Try with cookies file if exists
        File cookiesFile = new File(DownloadEngine.getBaseDir(), "config" + File.separator + "cookies.txt");
        if (cookiesFile.exists()) {
            log("   Intentando con archivo cookies.txt...");
            videos = getHistoryWithCookiesFile(ytDlpPath, cookiesFile, maxResults);
            if (!videos.isEmpty()) return videos;
        }

        // Approach 3: Try cookies from browser
        String browser = (String) browserCombo.getSelectedItem();
        log("   Intentando con cookies de " + browser + "...");
        log("   ⚠️ Cierra " + browser + " por completo (también procesos en segundo plano) antes de continuar: en Windows los navegadores bloquean la base de cookies.");
        videos = getHistoryFromBrowser(ytDlpPath, browser, maxResults);
        if (!videos.isEmpty()) return videos;

        // If all failed, show instructions
        log("");
        log("⚠️ No se pudo obtener el historial automáticamente.");
        log("   Opciones:");
        log("   1. Cierra el navegador completamente e intenta de nuevo");
        log("   2. Exporta cookies manualmente:");
        log("      - Instala extensión 'Get cookies.txt LOCALLY' en tu navegador");
        log("      - Ve a youtube.com, exporta cookies");
        log("      - Guarda el archivo como: config/cookies.txt");
        log("   3. Usa la opción 'Videos que me gustan' que funciona via API");

        return videos;
    }

    private String detectDefaultBrowser() {
        String local = System.getenv("LOCALAPPDATA"), roaming = System.getenv("APPDATA");
        if (local == null || roaming == null) return "edge";
        String[][] paths = {
            {"edge", local + "\\Microsoft\\Edge\\User Data"},
            {"chrome", local + "\\Google\\Chrome\\User Data"},
            {"firefox", roaming + "\\Mozilla\\Firefox\\Profiles"},
            {"brave", local + "\\BraveSoftware\\Brave-Browser\\User Data"},
            {"opera", roaming + "\\Opera Software\\Opera Stable"},
            {"vivaldi", local + "\\Vivaldi\\User Data"},
            {"chromium", local + "\\Chromium\\User Data"}
        };
        String first = null;
        boolean edgeFound = false;
        for (String[] b : paths) {
            if (new File(b[1]).isDirectory()) {
                if (b[0].equals("edge")) edgeFound = true;
                else if (first == null) first = b[0];
            }
        }
        // Edge viene con Windows: solo se prefiere si es el unico navegador encontrado
        // Edge viene con Windows: solo se prefiere si es el unico navegador encontrado
        return first != null ? first : "edge";
    }

    private List<String[]> getHistoryFromBrowser(String ytDlpPath, String browser, int maxResults) {
        List<String[]> videos = new ArrayList<>();
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(ytDlpPath);
            cmd.add("--flat-playlist");
            cmd.add("--print"); cmd.add("url");
            cmd.add("--print"); cmd.add("title");
            cmd.add("--no-check-certificates");
            cmd.add("--cookies-from-browser"); cmd.add(browser);
            cmd.add("--playlist-end"); cmd.add(String.valueOf(maxResults));
            cmd.add("https://www.youtube.com/feed/history");

            log("▶ " + String.join(" ", cmd));

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            List<String> lines = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("[") && !trimmed.startsWith("WARNING")
                        && !trimmed.startsWith("ERROR")) {
                    lines.add(trimmed);
                } else if (trimmed.contains("ERROR")) {
                    log("   " + trimmed);
                    String low = trimmed.toLowerCase();
                    if (low.contains("could not copy") || low.contains("dpapi") || low.contains("database is locked")
                            || low.contains("permission denied") || low.contains("decrypt")) {
                        log("   ⚠️ " + browser + " tiene bloqueada la base de cookies (o falla DPAPI). Cierra " + browser + " por completo (revisa el Administrador de tareas) e inténtalo de nuevo.");
                    } else if (low.contains("could not find")) {
                        log("   ⚠️ No se encontró " + browser + " en este equipo. Elige otro navegador en la lista.");
                    }
                }
            }
            p.waitFor();

            for (int i = 0; i + 1 < lines.size(); i += 2) {
                String vUrl = lines.get(i);
                if (!vUrl.startsWith("http")) vUrl = "https://www.youtube.com/watch?v=" + vUrl;
                videos.add(new String[]{vUrl, lines.get(i + 1)});
            }
        } catch (Exception e) {
            log("   ⚠️ Error con cookies del navegador: " + e.getMessage());
        }
        return videos;
    }

    private List<String[]> getHistoryWithCookiesFile(String ytDlpPath, File cookiesFile, int maxResults) {
        List<String[]> videos = new ArrayList<>();
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(ytDlpPath);
            cmd.add("--flat-playlist");
            cmd.add("--print"); cmd.add("url");
            cmd.add("--print"); cmd.add("title");
            cmd.add("--no-check-certificates");
            cmd.add("--cookies"); cmd.add(cookiesFile.getAbsolutePath());
            cmd.add("--playlist-end"); cmd.add(String.valueOf(maxResults));
            cmd.add("https://www.youtube.com/feed/history");

            log("▶ Usando cookies.txt");

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            List<String> lines = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("[") && !trimmed.startsWith("WARNING")
                        && !trimmed.startsWith("ERROR")) {
                    lines.add(trimmed);
                }
            }
            p.waitFor();

            for (int i = 0; i + 1 < lines.size(); i += 2) {
                String vUrl = lines.get(i);
                if (!vUrl.startsWith("http")) vUrl = "https://www.youtube.com/watch?v=" + vUrl;
                videos.add(new String[]{vUrl, lines.get(i + 1)});
            }
        } catch (Exception e) {
            log("   ⚠️ Error con cookies.txt: " + e.getMessage());
        }
        return videos;
    }

    private void downloadHistory() {
        int[] sel = historyList.getSelectedIndices();
        if (sel.length == 0) { JOptionPane.showMessageDialog(this, "Selecciona videos (Ctrl+A = todos)"); return; }
        File out = new File(outputDirField.getText().trim());
        if (!out.exists()) out.mkdirs();
        int fmtIdx = formatCombo.getSelectedIndex();
        boolean lyrics = lyricsCheckBox.isSelected() && fmtIdx == 2;
        List<String[]> dl = new ArrayList<>();
        for (int i : sel) if (i < historyVideos.size()) dl.add(historyVideos.get(i));
        setUI(false); logArea.setText("");
        final File outDir = out;
        new Thread(() -> {
            try {
                String yt = engine.findYtDlp(), ff = engine.findFfmpeg();
                if (yt == null) { log("❌ yt-dlp no encontrado."); SwingUtilities.invokeLater(() -> setUI(true)); return; }
                int err = 0;
                for (int i = 0; i < dl.size(); i++) {
                    if (engine.isCancelled()) break;
                    String[] v = dl.get(i);
                    boolean asAudio = lyrics && DownloadEngine.isLyricsTitle(v[1]);
                    DownloadEngine.Format fmt = asAudio ? DownloadEngine.Format.MP3 : getFormat();
                    log("\n[" + (i+1) + "/" + dl.size() + "] " + (asAudio?"🎤":"📺") + " " + v[1]);
                    List<String> cmd = engine.buildCommand(yt, ff, v[0], outDir, fmt, getQuality(), true, subfolderCheckBox.isSelected(), id3CheckBox.isSelected());
                    if (engine.runProcess(cmd) != 0) err++;
                }
                final int fe = err, ft = dl.size();
                SwingUtilities.invokeLater(() -> { progressBar.setValue(100); statusLabel.setText(ft+" videos, "+fe+" errores"); setUI(true); });
            } catch (Exception ex) { log("❌ "+ex.getMessage()); SwingUtilities.invokeLater(() -> setUI(true)); }
        }).start();
    }

    // === Drive Upload ===
    private void uploadDrive() {
        File out = new File(outputDirField.getText().trim());
        if (!out.exists() || out.listFiles() == null || out.listFiles().length == 0) {
            JOptionPane.showMessageDialog(this, "Carpeta vacía. Descarga videos primero."); return;
        }
        if (JOptionPane.showConfirmDialog(this, "¿Subir archivos a Google Drive?", "Confirmar",
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        setUI(false);
        new Thread(() -> {
            try {
                log("☁️ Subiendo a Drive...");
                SwingUtilities.invokeLater(() -> { statusLabel.setText("Subiendo..."); progressBar.setIndeterminate(true); });
                String fid = driveService.getOrCreateFolder();
                log("📁 Carpeta: YouTubeDescargas");
                final int[] up = {0}, sk = {0};
                int total = countFiles(out);
                driveService.uploadDirectory(out, fid, new GoogleDriveService.UploadProgressListener() {
                    public void onUploaded(String f) {
                        up[0]++; log("  ✅ "+f);
                        final int u = up[0];
                        SwingUtilities.invokeLater(() -> { progressBar.setIndeterminate(false); progressBar.setValue(u*100/total); });
                    }
                    public void onSkipped(String f) { sk[0]++; log("  ⏭️ "+f+" (existe)"); }
                });
                log("✅ "+up[0]+" subidos, "+sk[0]+" existían");
                SwingUtilities.invokeLater(() -> { progressBar.setValue(100); statusLabel.setText("Drive: "+up[0]+" subidos"); setUI(true); });
            } catch (Exception ex) {
                log("❌ "+ex.getMessage());
                SwingUtilities.invokeLater(() -> { progressBar.setIndeterminate(false); setUI(true); });
            }
        }).start();
    }

    // === Download URL ===
    private void startDownload() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) { JOptionPane.showMessageDialog(this, "Ingresa la URL."); return; }
        if (!url.contains("youtube.com") && !url.contains("youtu.be")) {
            JOptionPane.showMessageDialog(this, "URL no es de YouTube."); return;
        }
        File out = new File(outputDirField.getText().trim());
        if (!out.exists()) out.mkdirs();
        boolean isPlaylist = modeCombo.getSelectedIndex() == 0;
        boolean lyrics = lyricsCheckBox.isSelected() && formatCombo.getSelectedIndex() == 2 && isPlaylist;
        setUI(false); logArea.setText(""); engine.clearLastFile();
        log("🎬 Descargando... | " + (isPlaylist?"Playlist":"Video") + " | " + formatCombo.getSelectedItem());
        log("📂 " + out.getAbsolutePath());
        SwingUtilities.invokeLater(() -> { statusLabel.setText("Descargando..."); progressBar.setIndeterminate(true); });
        final File outDir = out;
        new Thread(() -> {
            try {
                String yt = engine.findYtDlp(), ff = engine.findFfmpeg();
                if (yt == null) { log("❌ yt-dlp no encontrado."); SwingUtilities.invokeLater(() -> setUI(true)); return; }
                if (ff != null) log("✅ ffmpeg: " + ff);

                if (lyrics) {
                    downloadWithLyrics(yt, ff, url, outDir);
                } else {
                    List<String> cmd = engine.buildCommand(yt, ff, url, outDir, getFormat(), getQuality(), !isPlaylist, subfolderCheckBox.isSelected(), id3CheckBox.isSelected());
                    int code = engine.runProcess(cmd);
                    if (code == 0) log("✅ Listo. Pulsa \"Abrir carpeta\" para ver los archivos.");
                    SwingUtilities.invokeLater(() -> {
                        progressBar.setIndeterminate(false);
                        progressBar.setValue(code == 0 ? 100 : 0);
                        progressBar.setString(code == 0 ? "¡Completado!" : "Error");
                        statusLabel.setText(code == 0 ? "Completado" : "Error: " + code);
                        setUI(true);
                    });
                }
            } catch (Exception ex) { log("❌ "+ex.getMessage()); SwingUtilities.invokeLater(() -> setUI(true)); }
        }).start();
    }

    private void downloadWithLyrics(String yt, String ff, String url, File out) throws Exception {
        log("🔍 Escaneando playlist...");
        List<String[]> vids = engine.getPlaylistInfo(yt, url);
        if (vids.isEmpty()) { log("❌ Sin videos."); SwingUtilities.invokeLater(() -> setUI(true)); return; }
        int lc = 0; for (String[] v : vids) if (DownloadEngine.isLyricsTitle(v[1])) lc++;
        log("📋 " + vids.size() + " videos: " + lc + " lyrics→MP3");
        int err = 0;
        for (int i = 0; i < vids.size(); i++) {
            if (engine.isCancelled()) break;
            boolean isL = DownloadEngine.isLyricsTitle(vids.get(i)[1]);
            DownloadEngine.Format fmt = isL ? DownloadEngine.Format.MP3 : DownloadEngine.Format.ORIGINAL;
            final int n = i + 1, t = vids.size();
            log("\n["+n+"/"+t+"] "+(isL?"🎤":"📺")+" "+vids.get(i)[1]);
            SwingUtilities.invokeLater(() -> { progressBar.setIndeterminate(false); progressBar.setValue(n*100/t); progressBar.setString(n+"/"+t); });
            List<String> cmd = engine.buildCommand(yt, ff, vids.get(i)[0], out, fmt, getQuality(), true, subfolderCheckBox.isSelected(), id3CheckBox.isSelected());
            if (engine.runProcess(cmd) != 0) err++;
        }
        final int fe = err;
        SwingUtilities.invokeLater(() -> { progressBar.setValue(100); statusLabel.setText(vids.size()+" videos, "+fe+" errores"); setUI(true); });
    }

    // === Helpers ===
    private DownloadEngine.Format getFormat() {
        switch (formatCombo.getSelectedIndex()) {
            case 0: return DownloadEngine.Format.MP3;
            case 1: return DownloadEngine.Format.MP4;
            default: return DownloadEngine.Format.ORIGINAL;
        }
    }
    private String getQuality() { return QUALITY_CODES[qualityCombo.getSelectedIndex()]; }
    private String getDefaultOutput() {
        return System.getProperty("user.home") + File.separator + "Downloads" + File.separator + "YouTubeDescargas";
    }
    private void browse() {
        JFileChooser c = new JFileChooser(outputDirField.getText());
        c.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (c.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) outputDirField.setText(c.getSelectedFile().getAbsolutePath());
    }
    /** Abre la carpeta de descargas; si hay un archivo recien descargado, lo selecciona en el Explorador. */
    private void openDownloadsFolder() {
        String txt = outputDirField.getText().trim();
        File dir;
        try {
            if (txt.isEmpty()) throw new IllegalArgumentException("esta vacia");
            dir = new File(txt).getAbsoluteFile();
            dir.toPath(); // lanza InvalidPathException si la ruta no es valida
            if (dir.exists() && !dir.isDirectory()) throw new IllegalArgumentException("no es una carpeta");
            if (!dir.exists() && !dir.mkdirs()) throw new IllegalArgumentException("no se pudo crear");
        } catch (Exception ex) {
            String msg = "No se puede abrir la carpeta de descargas: la ruta \"" + txt + "\" no es válida (" + ex.getMessage() + ").";
            log("❌ " + msg);
            JOptionPane.showMessageDialog(this, msg, "Abrir carpeta", JOptionPane.ERROR_MESSAGE);
            return;
        }
        File last = engine.getLastFile();
        boolean select = last != null && last.isFile();
        File target = select ? last.getAbsoluteFile() : dir;
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add("explorer.exe");
            if (select) { cmd.add("/select,"); cmd.add(target.getPath()); }
            else cmd.add(target.getPath());
            new ProcessBuilder(cmd).start(); // explorer.exe devuelve 1 aunque abra bien: no se valida el codigo
        } catch (Exception ex) {
            try {
                java.awt.Desktop.getDesktop().open(select ? target.getParentFile() : dir);
            } catch (Exception ex2) {
                String msg = "No se pudo abrir la carpeta \"" + dir + "\": " + ex2.getMessage();
                log("❌ " + msg);
                JOptionPane.showMessageDialog(this, msg, "Abrir carpeta", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void log(String m) { SwingUtilities.invokeLater(() -> { logArea.append(m+"\n"); logArea.setCaretPosition(logArea.getDocument().getLength()); }); }
    private void updateVisibility() {
        boolean orig = formatCombo.getSelectedIndex() == 2, pl = modeCombo.getSelectedIndex() == 0;
        qualityLabel.setVisible(orig); qualityCombo.setVisible(orig); lyricsCheckBox.setVisible(orig && pl);
    }
    private void autoDetect() {
        String u = urlField.getText().trim();
        modeCombo.setSelectedIndex(u.contains("list=") && !u.contains("watch?v=") ? 0 : 1);
        updateVisibility();
    }
    private void setUI(boolean on) {
        SwingUtilities.invokeLater(() -> {
            downloadBtn.setEnabled(on); urlField.setEnabled(on); formatCombo.setEnabled(on);
            modeCombo.setEnabled(on); qualityCombo.setEnabled(on); lyricsCheckBox.setEnabled(on);
            subfolderCheckBox.setEnabled(on); id3CheckBox.setEnabled(on); outputDirField.setEnabled(on); browseBtn.setEnabled(on);
            cancelBtn.setEnabled(!on);
            fetchHistoryBtn.setEnabled(on); // always enabled, history uses browser cookies
            downloadHistoryBtn.setEnabled(on && !historyVideos.isEmpty());
            uploadDriveBtn.setEnabled(on && authService.isLoggedIn());
            loadPlaylistsBtn.setEnabled(on && authService.isLoggedIn());
            loginBtn.setEnabled(on && !authService.isLoggedIn());
            logoutBtn.setEnabled(on && authService.isLoggedIn());
        });
    }
    private int countFiles(File d) {
        int c = 0; File[] fs = d.listFiles(); if (fs == null) return 0;
        for (File f : fs) c += f.isDirectory() ? countFiles(f) : 1; return c;
    }
}
