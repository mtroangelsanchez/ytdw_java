package com.ytdownloader;

import com.google.api.client.http.FileContent;
import com.google.api.services.drive.Drive;
import com.google.api.services.drive.model.File;
import com.google.api.services.drive.model.FileList;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * Uploads files to Google Drive using the official Drive API v3 SDK.
 */
public class GoogleDriveService {

    private static final String FOLDER_NAME = "YouTubeDescargas";
    private static final String FOLDER_MIME = "application/vnd.google-apps.folder";

    private final GoogleAuthService authService;

    public GoogleDriveService(GoogleAuthService authService) {
        this.authService = authService;
    }

    /**
     * Finds or creates the "YouTubeDescargas" folder in Drive root.
     */
    public String getOrCreateFolder() throws Exception {
        Drive drive = authService.getDriveService();

        // Search for existing folder
        String query = "name='" + FOLDER_NAME + "' and mimeType='" + FOLDER_MIME
                + "' and trashed=false";
        FileList result = drive.files().list()
                .setQ(query)
                .setFields("files(id, name)")
                .execute();

        if (result.getFiles() != null && !result.getFiles().isEmpty()) {
            return result.getFiles().get(0).getId();
        }

        // Create folder
        File folderMetadata = new File();
        folderMetadata.setName(FOLDER_NAME);
        folderMetadata.setMimeType(FOLDER_MIME);

        File folder = drive.files().create(folderMetadata)
                .setFields("id")
                .execute();
        return folder.getId();
    }

    /**
     * Uploads a single file to the specified Drive folder.
     * Skips if file already exists.
     */
    public UploadResult uploadFile(java.io.File localFile, String folderId) throws Exception {
        Drive drive = authService.getDriveService();

        // Check if already exists
        String query = "name='" + escapeName(localFile.getName()) + "'"
                + " and '" + folderId + "' in parents and trashed=false";
        FileList existing = drive.files().list()
                .setQ(query)
                .setFields("files(id)")
                .execute();

        if (existing.getFiles() != null && !existing.getFiles().isEmpty()) {
            return new UploadResult(localFile.getName(), true, existing.getFiles().get(0).getId());
        }

        // Upload
        File fileMetadata = new File();
        fileMetadata.setName(localFile.getName());
        fileMetadata.setParents(Collections.singletonList(folderId));

        String mimeType = guessMimeType(localFile.getName());
        FileContent mediaContent = new FileContent(mimeType, localFile);

        File uploaded = drive.files().create(fileMetadata, mediaContent)
                .setFields("id")
                .execute();

        return new UploadResult(localFile.getName(), false, uploaded.getId());
    }

    /**
     * Uploads all files from a directory recursively.
     */
    public void uploadDirectory(java.io.File dir, String parentFolderId,
                                UploadProgressListener listener) throws Exception {
        java.io.File[] files = dir.listFiles();
        if (files == null) return;

        for (java.io.File file : files) {
            if (file.isDirectory()) {
                String subFolderId = getOrCreateSubfolder(file.getName(), parentFolderId);
                uploadDirectory(file, subFolderId, listener);
            } else {
                UploadResult result = uploadFile(file, parentFolderId);
                if (listener != null) {
                    if (result.skipped) {
                        listener.onSkipped(result.fileName);
                    } else {
                        listener.onUploaded(result.fileName);
                    }
                }
            }
        }
    }

    private String getOrCreateSubfolder(String name, String parentId) throws Exception {
        Drive drive = authService.getDriveService();

        String query = "name='" + escapeName(name) + "' and mimeType='" + FOLDER_MIME
                + "' and '" + parentId + "' in parents and trashed=false";
        FileList result = drive.files().list()
                .setQ(query)
                .setFields("files(id)")
                .execute();

        if (result.getFiles() != null && !result.getFiles().isEmpty()) {
            return result.getFiles().get(0).getId();
        }

        File folderMetadata = new File();
        folderMetadata.setName(name);
        folderMetadata.setMimeType(FOLDER_MIME);
        folderMetadata.setParents(Collections.singletonList(parentId));

        return drive.files().create(folderMetadata).setFields("id").execute().getId();
    }

    private String escapeName(String name) {
        return name.replace("'", "\\'");
    }

    private String guessMimeType(String name) {
        String lower = name.toLowerCase();
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".m4a")) return "audio/mp4";
        if (lower.endsWith(".mkv")) return "video/x-matroska";
        if (lower.endsWith(".ogg")) return "audio/ogg";
        return "application/octet-stream";
    }

    public static class UploadResult {
        public final String fileName;
        public final boolean skipped;
        public final String fileId;

        public UploadResult(String fileName, boolean skipped, String fileId) {
            this.fileName = fileName;
            this.skipped = skipped;
            this.fileId = fileId;
        }
    }

    public interface UploadProgressListener {
        void onUploaded(String fileName);
        void onSkipped(String fileName);
    }
}
