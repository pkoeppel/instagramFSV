package org.fsv.instagramuploader;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.fsv.instagramuploader.model.ClubModel;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Map;

public class ClubSelector {
 private static final Logger logger = LoggerFactory.getLogger(ClubSelector.class);
 private static final Path CLUBS_FILE = Paths.get("src/main/resources/templates/clubs.json");
 private static final String LOGO_DIRECTORY = "src/main/resources/pictures/teamlogos/";
 private static final String LEGACY_OWN_YOUTH_CLUB = "SpG Treuener Land";
 private static volatile JSONObject clubs;
 private static volatile long clubsLastModified = -1;

 private ClubSelector() {
 }

 public static ClubModel getClubDetails(ClubModel club) throws IOException, ParseException {
   if (club == null) {
     logger.error("Cannot resolve a missing club");
     return null;
   }
	JSONObject clubsData = loadClubs();
	Object rawData = clubsData.get(club.getClubName());
	if (rawData == null) {
	 rawData = findBestClubMatch(clubsData, club.getClubName());
	}
	if (!(rawData instanceof JSONObject clubData)) {
	 logger.error("Club '{}' not found", club.getClubName());
	 return null;
	}
   Object fileName = clubData.get("fileName");
	if (fileName == null) {
	 logger.error("Club '{}' has no fileName", club.getClubName());
	 return null;
	}
	String saveName = fileName.toString();
	Object place = clubData.get("place");
	club.setClubPlace(place != null ? place.toString() : null);
	club.setClubLogoDir(LOGO_DIRECTORY + saveName + ".png");
	club.setSaveName(saveName);
	return club;
 }

 @SuppressFBWarnings(value = "WMI_WRONG_MAP_ITERATOR", justification = "JSONObject is a raw Map; keySet iteration with get is safe")
 private static Object findBestClubMatch(JSONObject clubsData, String clubName) {
	if (clubName == null || clubName.isBlank()) {
	 return null;
	}
	String normalized = normalize(clubName);
	for (Object key : clubsData.keySet()) {
	 String candidate = key.toString();
	 if (normalize(candidate).equals(normalized)) {
		return clubsData.get(key);
	 }
	}
	for (Object key : clubsData.keySet()) {
	 String candidate = key.toString();
	 String candidateNorm = normalize(candidate);
	 if (candidateNorm.contains(normalized) || normalized.contains(candidateNorm)) {
		return clubsData.get(key);
	 }
	}
	return null;
 }

 private static String normalize(String value) {
	return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
 }

 public static boolean isOwnYouthClub(ClubModel gameClub, Map<String, String> teamConfig) {
	String ownName = ownYouthName(teamConfig);
	return isSameClub(gameClub.getClubName(), ownName) || isSameClub(gameClub.getChangedName(), ownName);
 }

 public static ClubModel searchYouthClub(ClubModel gameClub, Map<String, String> teamConfig) throws IOException, ParseException {
	if (isOwnYouthClub(gameClub, teamConfig)) {
	 return searchOwnYouthClub(teamConfig);
	}
	return gameClub.getClubName() != null ? searchClubDetails(gameClub.getClubName().replaceAll("\\s*\\([^)]*\\)", "").trim()) : null;
 }

 public static ClubModel searchOwnYouthClub(Map<String, String> teamConfig) throws IOException, ParseException {
	String ownName = ownYouthName(teamConfig);
	String logoClub = teamConfig.get("club-logo");
	ClubModel logo = searchClubDetails(logoClub != null && !logoClub.isBlank() ? logoClub : ownName);
	if (logo == null) {
	 return null;
	}
	return new ClubModel(ownName, null, logo.getClubPlace(), logo.getClubLogoDir(), logo.getSaveName(), null);
 }

 private static String ownYouthName(Map<String, String> teamConfig) {
	String name = teamConfig.get("club-name");
	return name != null && !name.isBlank() ? name.trim() : LEGACY_OWN_YOUTH_CLUB;
 }

 private static boolean isSameClub(String first, String second) {
	return first != null && second != null && !normalize(first).isEmpty() && normalize(first).equals(normalize(second));
 }

 public static ClubModel searchClubDetails(String club) throws IOException, ParseException {
	return getClubDetails(new ClubModel(club, null, null, null, null, null));
 }

 public static BufferedImage readLogo(ClubModel club) throws IOException {
	if (club == null || club.getClubLogoDir() == null) {
	 throw new IOException("Club logo is not configured");
	}
	Path logoDirectory = Paths.get(LOGO_DIRECTORY).toAbsolutePath().normalize();
	Path logoFile = Paths.get(club.getClubLogoDir()).toAbsolutePath().normalize();
	if (!logoFile.startsWith(logoDirectory)) {
	 throw new IOException("Club logo is outside of the logo directory: " + club.getClubLogoDir());
	}
	return ImageIO.read(logoFile.toFile());
 }

 private static JSONObject loadClubs() throws IOException, ParseException {
	long lastModified = Files.getLastModifiedTime(CLUBS_FILE).toMillis();
	JSONObject result = clubs;
	if (result == null || clubsLastModified != lastModified) {
	 synchronized (ClubSelector.class) {
		if (clubs == null || clubsLastModified != lastModified) {
		 try (InputStreamReader reader = new InputStreamReader(Files.newInputStream(CLUBS_FILE), StandardCharsets.UTF_8)) {
			clubs = (JSONObject) new JSONParser().parse(reader);
			clubsLastModified = lastModified;
		 }
		}
		result = clubs;
	 }
	}
	return result;
 }
}
