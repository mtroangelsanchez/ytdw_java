package com.ytdownloader;

import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.extensions.java6.auth.oauth2.AuthorizationCodeInstalledApp;
import com.google.api.client.extensions.jetty.auth.oauth2.LocalServerReceiver;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleClientSecrets;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.jackson2.JacksonFactory;
import com.google.api.client.util.store.FileDataStoreFactory;
import com.google.api.services.drive.Drive;
import com.google.api.services.youtube.YouTube;

import java.io.*;
import java.util.Arrays;
import java.util.List;

/**
 * Manages Google OAuth2 authentication using official Google SDK.
 */
public class GoogleAuthService {

    private static final String APP_NAME = "YouTube Playlist Downloader";
    private static final JsonFactory JSON_FACTORY = JacksonFactory.getDefaultInstance();
    private static final List<String> SCOPES = Arrays.asList(
            "https://www.googleapis.com/auth/youtube.readonly",
            "https://www.googleapis.com/auth/drive.file"
    );

    private static final int AUTH_PORT = -1; // dynamic port

    private final File configDir;
    private final File dataDir; // writable location for tokens
    private NetHttpTransport httpTransport;
    private Credential credential;

    public GoogleAuthService(File baseDir) {
        this.configDir = new File(baseDir, "config");
        if (System.getProperty("ytdownloader.home") != null) {
            // Packaged app: app folder may be read-only; keep tokens in %APPDATA%
            String appData = System.getenv("APPDATA");
            File root = appData != null ? new File(appData) : new File(System.getProperty("user.home"));
            this.dataDir = new File(root, "YouTubeDownloader");
        } else {
            this.dataDir = configDir;
        }
        if (!dataDir.exists()) dataDir.mkdirs();
        if (!configDir.exists()) configDir.mkdirs();
    }

    private File findCredentialsFile() {
        File f = new File(configDir, "google_credentials.json");
        File alt = new File(dataDir, "google_credentials.json");
        return (!f.exists() && alt.exists()) ? alt : f;
    }

    public boolean hasCredentialsFile() {
        return findCredentialsFile().exists();
    }

    /** Folder where the imported credentials file is stored. */
    public File getCredentialsTargetDir() {
        return dataDir;
    }

    /**
     * Validates a downloaded OAuth client JSON (client_id and client_secret present)
     * and copies it to the writable credentials location. Never logs the secret.
     */
    public void importCredentials(File source) throws Exception {
        String json = new String(java.nio.file.Files.readAllBytes(source.toPath()), "UTF-8");
        String clientId = extractValue(json, "client_id");
        String clientSecret = extractValue(json, "client_secret");
        if (clientId == null || clientId.isEmpty() || clientSecret == null || clientSecret.isEmpty()) {
            throw new Exception("El archivo no es válido: no contiene client_id y client_secret.\n"
                    + "Descarga el JSON de un ID de cliente OAuth de tipo 'Aplicación de escritorio'.");
        }
        if (!dataDir.exists()) dataDir.mkdirs();
        java.nio.file.Files.copy(source.toPath(), new File(dataDir, "google_credentials.json").toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Authenticates with Google. Opens browser if needed.
     * Tokens are stored in config/tokens/ for reuse.
     */
    public Credential authorize() throws Exception {
        httpTransport = GoogleNetHttpTransport.newTrustedTransport();

        File credFile = findCredentialsFile();
        if (!credFile.exists()) {
            throw new Exception("Archivo config/google_credentials.json no encontrado.\n"
                    + "Descárgalo de Google Cloud Console (OAuth 2.0 → Aplicación de escritorio).");
        }

        GoogleClientSecrets clientSecrets;
        try (InputStream in = new FileInputStream(credFile)) {
            // Try loading as-is first (Google's format: {"installed":{...}})
            try {
                clientSecrets = GoogleClientSecrets.load(JSON_FACTORY, new InputStreamReader(in));
                // Validate it loaded correctly
                if (clientSecrets.getDetails() == null || clientSecrets.getDetails().getClientId() == null) {
                    throw new Exception("formato incorrecto");
                }
            } catch (Exception e) {
                // Flat format: {"client_id":"...", "client_secret":"..."}
                // Convert to Google's expected format
                in.close();
                clientSecrets = loadFlatCredentials(credFile);
            }
        }

        File tokenDir = new File(dataDir, "tokens");
        GoogleAuthorizationCodeFlow flow = new GoogleAuthorizationCodeFlow.Builder(
                httpTransport, JSON_FACTORY, clientSecrets, SCOPES)
                .setDataStoreFactory(new FileDataStoreFactory(tokenDir))
                .setAccessType("offline")
                .build();

        LocalServerReceiver receiver = new LocalServerReceiver.Builder()
                .setHost("localhost")
                .setPort(AUTH_PORT)
                .setCallbackPath("/callback")
                .build();

        System.out.println("[AUTH] Callback server en: http://localhost:" + receiver.getPort() + "/callback");

        credential = new AuthorizationCodeInstalledApp(flow, receiver).authorize("user");
        System.out.println("[AUTH] Autenticación completada.");
        return credential;
    }

    private GoogleClientSecrets loadFlatCredentials(File credFile) throws Exception {
        // Read flat JSON and wrap in {"installed":{...}} format
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(credFile), "UTF-8"))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        }
        String json = sb.toString().trim();

        // Extract client_id and client_secret manually
        String clientId = extractValue(json, "client_id");
        String clientSecret = extractValue(json, "client_secret");

        if (clientId == null || clientSecret == null) {
            throw new Exception("No se encontró client_id o client_secret en google_credentials.json");
        }

        // Build proper format
        String wrapped = "{\"installed\":{"
                + "\"client_id\":\"" + clientId + "\","
                + "\"client_secret\":\"" + clientSecret + "\","
                + "\"auth_uri\":\"https://accounts.google.com/o/oauth2/auth\","
                + "\"token_uri\":\"https://oauth2.googleapis.com/token\","
                + "\"redirect_uris\":[\"http://localhost\"]"
                + "}}";

        return GoogleClientSecrets.load(JSON_FACTORY,
                new java.io.StringReader(wrapped));
    }

    private String extractValue(String json, String key) {
        String pattern = "\"" + key + "\"";
        int idx = json.indexOf(pattern);
        if (idx < 0) return null;
        int colonIdx = json.indexOf(':', idx + pattern.length());
        if (colonIdx < 0) return null;
        String after = json.substring(colonIdx + 1).trim();
        if (after.startsWith("\"")) {
            int end = after.indexOf('"', 1);
            return end > 0 ? after.substring(1, end) : null;
        }
        return null;
    }

    /**
     * Returns true if there are stored tokens (may still need refresh).
     */
    public boolean hasStoredTokens() {
        File tokenDir = new File(dataDir, "tokens");
        return tokenDir.exists() && tokenDir.listFiles() != null
                && tokenDir.listFiles().length > 0;
    }

    /**
     * Deletes stored tokens (logout).
     */
    public void logout() {
        File tokenDir = new File(dataDir, "tokens");
        if (tokenDir.exists()) {
            File[] files = tokenDir.listFiles();
            if (files != null) {
                for (File f : files) f.delete();
            }
        }
        credential = null;
    }

    public boolean isLoggedIn() {
        return credential != null;
    }

    public YouTube getYouTubeService() throws Exception {
        if (credential == null) authorize();
        return new YouTube.Builder(httpTransport, JSON_FACTORY, credential)
                .setApplicationName(APP_NAME)
                .build();
    }

    public Drive getDriveService() throws Exception {
        if (credential == null) authorize();
        return new Drive.Builder(httpTransport, JSON_FACTORY, credential)
                .setApplicationName(APP_NAME)
                .build();
    }

    public NetHttpTransport getHttpTransport() {
        return httpTransport;
    }

    public static JsonFactory getJsonFactory() {
        return JSON_FACTORY;
    }
}
