package org.fsv.instagramuploader;

import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.extensions.java6.auth.oauth2.AuthorizationCodeInstalledApp;
import com.google.api.client.extensions.jetty.auth.oauth2.LocalServerReceiver;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleClientSecrets;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.AbstractInputStreamContent;
import com.google.api.client.http.ByteArrayContent;
import com.google.api.client.http.FileContent;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.util.store.FileDataStoreFactory;
import com.google.api.services.drive.Drive;
import com.google.api.services.drive.DriveScopes;
import com.google.api.services.drive.model.FileList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public final class GoogleDriveService {
	private static final Logger logger = LoggerFactory.getLogger(GoogleDriveService.class);
	private static final String APPLICATION_NAME = "Instagram Uploader";
	private static final GsonFactory JSON_FACTORY = GsonFactory.getDefaultInstance();
	private static final String DEFAULT_CREDENTIALS_FILE_PATH = "src/main/resources/templates/googleCred.json";
	private static final String DEFAULT_TOKENS_DIRECTORY_PATH = "tokens"; // Ordner für gespeicherte Refresh-Tokens

	public static final String FOLDER_FRONTAL_ID = "13LlItQJV3BhqqVOG760cZNG9Zj2tNINu";
	public static final String FOLDER_SEITLICH_ID = "1qUvNVc4XM5AXbA9iKK0a8hi4qhPr5kRh";
	
	private static final ExecutorService UPLOAD_EXECUTOR = Executors.newFixedThreadPool(2, runnable -> {
		Thread thread = new Thread(runnable, "drive-upload");
		thread.setDaemon(true);
		return thread;
	});

	private Drive drive;
	private String targetFolderId;
	
	public GoogleDriveService() {
		initDrive();
	}

	public GoogleDriveService(String team, String folderName, String dateFolder) {
		initDrive();
		if (drive != null) {
			try {
				// Ordnerstruktur: Meine Ablage -> Bilder -> Spieltage -> <Team> -> <Gegner> -> <Datum>
				String bilderFolderId = "1mcuySGtiAw6O9bE17xthqeKU_I1jBz6d";
				String spieltageFolderId = getFolder(bilderFolderId, "Spieltage");
				String teamFolderId = getFolder(spieltageFolderId, resolveTeamFolderName(team));
				String opponentFolderId = getFolder(teamFolderId, folderName);
				this.targetFolderId = getFolder(opponentFolderId, dateFolder);
			} catch (IOException e) {
				logger.error("Fehler beim Initialisieren der Spieltage-Ordnerstruktur", e);
			}
		}
	}

	private static File getSafeCredentialsFile() {
		String rawPath = System.getenv("GOOGLE_CREDENTIALS_FILE");
		if (rawPath == null || rawPath.isBlank()) {
			rawPath = System.getProperty("google.credentials.file");
		}
		if (rawPath != null && !rawPath.isBlank()) {
			Path normalized = Paths.get(rawPath.trim()).normalize();
			if (!normalized.toString().contains("..")) {
				return normalized.toFile();
			}
		}
		File defaultFile = new File(DEFAULT_CREDENTIALS_FILE_PATH);
		if (defaultFile.exists()) {
			return defaultFile;
		}
		File configFallback = new File("config/googleCred.json");
		if (configFallback.exists()) {
			return configFallback;
		}
		return defaultFile;
	}

	private static File getSafeTokensDir() {
		String rawPath = System.getenv("GOOGLE_TOKENS_DIR");
		if (rawPath == null || rawPath.isBlank()) {
			rawPath = System.getProperty("google.tokens.dir");
		}
		if (rawPath != null && !rawPath.isBlank()) {
			Path normalized = Paths.get(rawPath.trim()).normalize();
			if (!normalized.toString().contains("..")) {
				return normalized.toFile();
			}
		}
		return new File(DEFAULT_TOKENS_DIRECTORY_PATH);
	}

	private void initDrive() {
		try {
			// 1. Load Client Secrets
			File credentialsFile = getSafeCredentialsFile();
			if (!credentialsFile.exists()) {
				logger.warn("Credentials-Datei nicht gefunden unter: {}", credentialsFile.getAbsolutePath());
				return;
			}
			GoogleClientSecrets clientSecrets;
			try (InputStream in = Files.newInputStream(credentialsFile.toPath())) {
				clientSecrets = GoogleClientSecrets.load(JSON_FACTORY, new InputStreamReader(in, StandardCharsets.UTF_8));
			}
			
			// 2. Build flow and trigger user authorization if needed
			File tokensDir = getSafeTokensDir();
			GoogleAuthorizationCodeFlow flow = new GoogleAuthorizationCodeFlow.Builder(
							GoogleNetHttpTransport.newTrustedTransport(), JSON_FACTORY, clientSecrets,
							Collections.singletonList(DriveScopes.DRIVE))
							.setDataStoreFactory(new FileDataStoreFactory(tokensDir))
							.setAccessType("offline")
							.build();
			
			Credential credential = flow.loadCredential("user");
			if (credential == null) {
				logger.warn("Kein gespeichertes Token gefunden! Authentifizierung auf dem Server nicht möglich.");
				return;
			}
			
			// 3. Build Drive API
			drive = new Drive.Builder(GoogleNetHttpTransport.newTrustedTransport(), JSON_FACTORY, credential)
							.setApplicationName(APPLICATION_NAME)
							.build();
			logger.info("Google Drive service initialized successfully.");
		} catch (IOException | GeneralSecurityException e) {
			logger.error("Fehler bei OAuth-Autorisierung für Google Drive", e);
		}
	}

	public boolean isAvailable() {
		return drive != null;
	}
	
	private String resolveTeamFolderName(String team) {
		if (team == null || team.isBlank()) {
			logger.warn("Keine Mannschaft angegeben, verwende '1. Mannschaft' als Standard");
			return "1. Mannschaft";
		}
		String normalized = team.trim();
		if (normalized.matches("\\d+")) {
			return normalized + ". Mannschaft";
		}
		if (normalized.matches("\\d+\\. Mannschaft")) {
			return normalized;
		}
		logger.warn("Unerwarteter Mannschaftswert '{}', verwende '1. Mannschaft' als Standard", team);
		return "1. Mannschaft";
	}
	
	private String createFolder(String folderId, String folderName) {
		com.google.api.services.drive.model.File fileMetadata = new com.google.api.services.drive.model.File();
		fileMetadata.setName(folderName);
		fileMetadata.setMimeType("application/vnd.google-apps.folder");
		if (!Objects.equals(folderId, "")) {
			fileMetadata.setParents(Collections.singletonList(folderId));
		}
		try {
			com.google.api.services.drive.model.File file = drive.files().create(fileMetadata)
							.setSupportsAllDrives(true)
							.setFields("id")
							.execute();
			logger.info("Created Google Drive folder '{}': id={}", folderName, file.getId());
			return file.getId();
		} catch (IOException e) {
			logger.error("Could not create Google Drive folder '{}' under parent '{}': {}", folderName, folderId, e.getMessage(), e);
		}
		return "";
	}

	private String getFolder(String folderId, String folderName) throws IOException {
		String escapedName = folderName.replace("'", "\\'");
		String setQ = "mimeType='application/vnd.google-apps.folder' and trashed=false and name='" + escapedName + "'";
		if (!Objects.equals(folderId, "")) {
			setQ += " and '" + folderId + "' in parents";
		}
		FileList result = drive.files().list()
						.setQ(setQ)
						.setSupportsAllDrives(true)
						.setIncludeItemsFromAllDrives(true)
						.setPageSize(3)
						.execute();
		List<com.google.api.services.drive.model.File> files = result.getFiles();
		if (files != null && !files.isEmpty()) {
			return files.get(0).getId();
		}
		logger.warn("Google Drive folder '{}' not found under '{}', creating it.", folderName, folderId);
		return createFolder(folderId, folderName);
	}
	
	public void uploadFileToFolder(File file) {
		uploadFileToFolder(file, file.getName());
	}
	
	public void uploadFileToFolder(File file, String driveFileName) {
		if (drive == null) {
			logger.error("Skipping Google Drive upload for '{}': drive service is not initialized (check credentials/OAuth)", driveFileName);
			return;
		}
		if (targetFolderId == null || targetFolderId.isBlank()) {
			logger.error("Skipping Google Drive upload for '{}': target folder is not available (folder creation may have failed)", driveFileName);
			return;
		}
		String mimeType = driveFileName.toLowerCase(Locale.ROOT).endsWith(".png") ? "image/png" : "image/jpeg";
		uploadContentToFolder(new FileContent(mimeType, file), driveFileName);
	}

	private void uploadContentToFolder(AbstractInputStreamContent mediaContent, String driveFileName) {
		com.google.api.services.drive.model.File fileMetadata = new com.google.api.services.drive.model.File();
		fileMetadata.setParents(Collections.singletonList(targetFolderId));
		fileMetadata.setName(driveFileName);
		try {
			com.google.api.services.drive.model.File uploadedFile = drive.files().create(fileMetadata, mediaContent)
							.setFields("id")
							.setSupportsAllDrives(true)
							.execute();
			logger.info("Uploaded image to Google Drive: fileName='{}', id='{}'", driveFileName, uploadedFile.getId());
			
		} catch (IOException e) {
			logger.error("Could not upload image '{}' to Google Drive folder '{}'", driveFileName, targetFolderId, e);
		}
	}
	
	public void uploadImageToFolder(BufferedImage image, String fileName) {
		if (drive == null || targetFolderId == null || targetFolderId.isBlank()) {
			logger.error("Skipping Google Drive upload for '{}': service is unavailable (drive={}, targetFolderId={})", fileName, drive != null, targetFolderId == null ? "null" : (targetFolderId.isBlank() ? "blank" : targetFolderId));
			return;
		}
		BufferedImage snapshot = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = snapshot.createGraphics();
		try {
			graphics.drawImage(image, 0, 0, null);
		} finally {
			graphics.dispose();
		}
		UPLOAD_EXECUTOR.execute(() -> encodeAndUpload(snapshot, fileName));
	}

	private void encodeAndUpload(BufferedImage image, String fileName) {
		try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			ImageIO.write(image, "png", output);
			uploadContentToFolder(new ByteArrayContent("image/png", output.toByteArray()), fileName);
		} catch (IOException | RuntimeException e) {
			logger.error("Could not prepare image '{}' for Google Drive upload", fileName, e);
		}
	}

	public String uploadFileToFolderId(File file, String folderId, String driveFileName) {
		if (drive == null) {
			logger.error("Skipping Google Drive upload for '{}': drive service is not initialized", driveFileName);
			return null;
		}
		if (folderId == null || folderId.isBlank()) {
			logger.error("Skipping Google Drive upload for '{}': folder ID is null or blank", driveFileName);
			return null;
		}
		com.google.api.services.drive.model.File fileMetadata = new com.google.api.services.drive.model.File();
		fileMetadata.setParents(Collections.singletonList(folderId));
		fileMetadata.setName(driveFileName);
		String mimeType = (driveFileName != null && driveFileName.toLowerCase(Locale.ROOT).endsWith(".png")) ? "image/png" : "image/jpeg";
		FileContent mediaContent = new FileContent(mimeType, file);
		try {
			com.google.api.services.drive.model.File uploaded = drive.files().create(fileMetadata, mediaContent)
					.setFields("id, name")
					.setSupportsAllDrives(true)
					.execute();
			logger.info("Uploaded player file '{}' to Google Drive folder '{}': id='{}'", driveFileName, folderId, uploaded.getId());
			return uploaded.getId();
		} catch (IOException e) {
			logger.error("Could not upload player file '{}' to Google Drive folder '{}'", driveFileName, folderId, e);
			return null;
		}
	}

	public boolean deleteFile(String fileId) {
		if (drive == null || fileId == null || fileId.isBlank()) {
			return false;
		}
		try {
			drive.files().delete(fileId)
					.setSupportsAllDrives(true)
					.execute();
			logger.info("Deleted Google Drive file with id='{}'", fileId);
			return true;
		} catch (IOException e) {
			logger.error("Could not delete Google Drive file id='{}'", fileId, e);
			return false;
		}
	}

	public List<com.google.api.services.drive.model.File> findFilesInFolder(String folderId, String searchName) {
		if (drive == null || folderId == null || folderId.isBlank()) {
			return Collections.emptyList();
		}
		try {
			String q = "'" + folderId + "' in parents and trashed = false";
			if (searchName != null && !searchName.isBlank()) {
				String escaped = searchName.replace("'", "\\'");
				q += " and name contains '" + escaped + "'";
			}
			FileList result = drive.files().list()
					.setQ(q)
					.setFields("files(id, name)")
					.setSupportsAllDrives(true)
					.setIncludeItemsFromAllDrives(true)
					.execute();
			return result.getFiles() != null ? result.getFiles() : Collections.emptyList();
		} catch (IOException e) {
			logger.error("Could not query files in Google Drive folder '{}' with query '{}'", folderId, searchName, e);
			return Collections.emptyList();
		}
	}

	public void deleteFilesByNameInFolder(String folderId, String searchName) {
		List<com.google.api.services.drive.model.File> files = findFilesInFolder(folderId, searchName);
		for (com.google.api.services.drive.model.File f : files) {
			logger.info("Deleting matching file '{}' (id={}) from folder {}", f.getName(), f.getId(), folderId);
			deleteFile(f.getId());
		}
	}

	public void deletePlayerImages(String playerName, String frontalDriveId, String seitlichDriveId, String frontalFileName, String seitlichFileName) {
		if (drive == null) {
			logger.warn("Skipping Google Drive player image deletion: Drive service is not available.");
			return;
		}
		if (frontalDriveId != null && !frontalDriveId.isBlank()) {
			deleteFile(frontalDriveId);
		}
		if (seitlichDriveId != null && !seitlichDriveId.isBlank()) {
			deleteFile(seitlichDriveId);
		}
		if (frontalFileName != null && !frontalFileName.isBlank()) {
			deleteFilesByNameInFolder(FOLDER_FRONTAL_ID, frontalFileName);
		}
		if (seitlichFileName != null && !seitlichFileName.isBlank()) {
			deleteFilesByNameInFolder(FOLDER_SEITLICH_ID, seitlichFileName);
		}
		if (playerName != null && !playerName.isBlank()) {
			String[] parts = playerName.trim().split("\\s+");
			String lastName = parts.length > 1 ? parts[parts.length - 1] : parts[0];
			if (lastName.length() >= 3) {
				deleteFilesByNameInFolder(FOLDER_FRONTAL_ID, lastName);
				deleteFilesByNameInFolder(FOLDER_SEITLICH_ID, lastName);
			}
		}
	}
	/*
	private static String getPathToGoogleCredentials() {
		String configuredPath = System.getenv("GOOGLE_CREDENTIALS_FILE");
		if (configuredPath != null && !configuredPath.isBlank()) {
			return configuredPath;
		}
		String currentDirectory = System.getProperty("user.dir");
		return Paths.get(currentDirectory, "src/main/resources/templates/googleCred.json").toString();
	}
	*/
}