package org.fsv.instagramuploader;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jakarta.servlet.http.HttpServletResponse;
import org.fsv.instagramuploader.bot.TelegramBot;
import org.fsv.instagramuploader.men.LineupCreator;
import org.fsv.instagramuploader.men.MatchdayCreator;
import org.fsv.instagramuploader.men.ResultCreator;
import org.fsv.instagramuploader.men.ScoreCreator;
import org.fsv.instagramuploader.model.GameModel;
import org.fsv.instagramuploader.model.PlayerModel;
import org.fsv.instagramuploader.model.ResultModel;
import org.fsv.instagramuploader.service.BirthdayCreator;
import org.fsv.instagramuploader.service.PlayerImageService;
import org.fsv.instagramuploader.youth.MatchdaysCreator;
import org.fsv.instagramuploader.youth.ResultsCreator;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@RestController
public class Controller {
 private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
 private static final Logger logger = LoggerFactory.getLogger(Controller.class);
  private static final DateTimeFormatter GAME_TIME_FORMAT = DateTimeFormatter.ofPattern("H:mm");
  private static final int FIRST_TEAM_KEY = 1;
  private final Set<String> sentMatchTimeNotifications = new HashSet<>();

 @Autowired
 private TelegramBot telegramBot;

 @Autowired(required = false)
 private BirthdayCreator birthdayCreator;

 @Autowired(required = false)
 private PlayerImageService playerImageService;

 @Autowired(required = false)
 private GoogleDriveService googleDriveService;

 MatchdaysCreator msc;
 ResultsCreator rsc;
 MatchdayCreator mc;
 ResultCreator rc;
  ScoreCreator sc;
 LineupCreator lineupCreator;

 public Controller() {
	this.msc = new MatchdaysCreator();
	this.rsc = new ResultsCreator();
	this.mc = new MatchdayCreator();
	this.rc = new ResultCreator();
   this.sc = new ScoreCreator();
	this.lineupCreator = new LineupCreator();
 }

 @GetMapping("/getMatches")
 public ResponseEntity<JSONObject> getMatches() {
	try {
	 JSONObject result = (JSONObject) readJsonFile("allMatches.json");
	 logger.debug("Loaded schedules for {} teams from allMatches.json", result.size());
	 return new ResponseEntity<>(result, HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not load allMatches.json", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @Scheduled(cron = "0 0 8 * * *", zone = "Europe/Berlin")
 public void updateNextMatchesScheduled() {
	long startedAt = System.currentTimeMillis();
	try {
	 logger.info("Scheduled Fussball.de match update started");
	 Helper.updateNextMatchesFromFBDE();
	 logger.info("Scheduled Fussball.de match update completed in {} ms", System.currentTimeMillis() - startedAt);
	 sendAutomaticHerrenMatchHints();
	 sendAutomaticBirthdayWishes();
	} catch (IOException | URISyntaxException e) {
	 logger.error("Scheduled update of allMatches.json failed", e);
	}
 }

 @SuppressFBWarnings(value = "WMI_WRONG_MAP_ITERATOR", justification = "JSONObject is a raw Map; keySet iteration with get is safe")
 private void sendAutomaticHerrenMatchHints() {
	try {
	 JSONObject allMatches = (JSONObject) readJsonFile("allMatches.json");
	 ZoneId berlin = ZoneId.of("Europe/Berlin");
	 LocalDate previewDate = LocalDate.now(berlin).plusDays(2);
	 DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy");
	 int sentHints = 0;
	 for (Object teamObj : allMatches.keySet()) {
		String team = teamObj.toString();
		Object gamesObj = allMatches.get(teamObj);
		if (!(gamesObj instanceof JSONArray games)) {
		 continue;
		}
		for (Object gameObj : games) {
		 if (!(gameObj instanceof JSONObject game)) {
			continue;
		 }
		 Object gameDateObj = game.get("gameDate");
		 if (gameDateObj == null) {
			continue;
		 }
		 try {
			LocalDate gameDate = LocalDate.parse(gameDateObj.toString());
			if (previewDate.equals(gameDate)) {
			 String home = getMatchClubName(game.get("homeTeam"));
			 String away = getMatchClubName(game.get("awayTeam"));
			 Object timeObj = game.get("gameTime");
			 String time = timeObj != null ? timeObj.toString() : "";
			 Object competitionObj = game.get("competition");
			 String competition = competitionObj != null ? competitionObj.toString() : "";
			 String message = String.format("Erinnerung: In 2 Tagen findet ein Herren-Spiel statt:%n%n%s | %s Uhr | %s%n%s - %s",
					 gameDate.format(dateFormatter), time, competition, home, away);
			 if (telegramBot != null) {
				telegramBot.sendAutomaticMatchReminder(message, "Spieltagsvorschau erstellen", "createPreview", team, game);
				sentHints++;
			 } else {
				logger.warn("TelegramBot not available; cannot send automatic match hint");
			 }
			}
		 } catch (RuntimeException e) {
			logger.error("Could not process game for team '{}' during automatic match hint check", team, e);
		 }
		}
	 }
	 logger.info("Sent {} automatic Herren match hint(s)", sentHints);
	} catch (IOException | ParseException | RuntimeException e) {
	 logger.error("Automatic Herren match hint check failed", e);
	}
 }
  
  @Scheduled(cron = "0 * * * * *", zone = "Europe/Berlin")
  public void sendMatchTimeNotifications() {
    try {
      JSONObject allMatches = (JSONObject) readJsonFile("allMatches.json");
      Object gamesObject = allMatches.get(String.valueOf(FIRST_TEAM_KEY));
      if (!(gamesObject instanceof JSONArray games)) {
        return;
      }
      ZonedDateTime now = ZonedDateTime.now(ZoneId.of("Europe/Berlin")).withSecond(0).withNano(0);
      for (Object gameObject : games) {
        if (!(gameObject instanceof JSONObject game)) {
          continue;
        }
        notifyForElapsedMatchTime(game, now, 45);
        notifyForElapsedMatchTime(game, now, 110);
      }
    } catch (IOException | ParseException | RuntimeException e) {
      logger.error("Match time notification check failed", e);
    }
  }
  
  private void notifyForElapsedMatchTime(JSONObject game, ZonedDateTime now, int elapsedMinutes) {
    try {
      Object dateObj = game.get("gameDate");
      Object timeObj = game.get("gameTime");
      if (dateObj == null || timeObj == null) {
        logger.warn("Skipping match time notification because date/time is missing: {}", game);
        return;
      }
      LocalDate date = LocalDate.parse(dateObj.toString());
      LocalTime time = LocalTime.parse(timeObj.toString(), GAME_TIME_FORMAT);
      ZonedDateTime kickoff = ZonedDateTime.of(LocalDateTime.of(date, time), now.getZone());
      if (!now.isEqual(kickoff.plusMinutes(elapsedMinutes))) {
        return;
      }
      Object gameUrlObj = game.get("gameUrl");
      String gameId = gameUrlObj != null ? gameUrlObj.toString() : date + "T" + time;
      String notificationKey = gameId + "-" + elapsedMinutes;
      if (telegramBot != null) {
        String message = elapsedMinutes == 45
                ? "Erinnerung posten des Halbzeitstandes"
                : "Erinnerung posten des Endstands";
        String action = elapsedMinutes == 45 ? "createHalftime" : "createFinish";
        String buttonText = elapsedMinutes == 45 ? "Halbzeitstand erstellen" : "Endstand erstellen";
        telegramBot.sendAutomaticMatchReminder(message, buttonText, action, String.valueOf(FIRST_TEAM_KEY), game);
        sentMatchTimeNotifications.add(notificationKey);
        logger.info("Sent {} minute notification with direct action '{}'", elapsedMinutes, action);
      }
    } catch (DateTimeException e) {
      logger.warn("Skipping match time notification for malformed game data: {}", game, e);
    }
  }
  
  private String getMatchClubName(Object club) {
    if (club instanceof Map<?, ?> clubMap && clubMap.get("clubName") != null) {
      return clubMap.get("clubName").toString();
    }
    return "?";
  }
  
  @GetMapping("/getNextMatches")
 public ResponseEntity<JSONObject> getNextMatches() {
	long startedAt = System.currentTimeMillis();
	try {
	 logger.info("Manual Fussball.de match update started");
	 Helper.updateNextMatchesFromFBDE();
	 JSONObject result = (JSONObject) readJsonFile("allMatches.json");
	 logger.info("Manual Fussball.de match update completed for {} teams in {} ms", result.size(), System.currentTimeMillis() - startedAt);
	 return new ResponseEntity<>(result, HttpStatus.OK);
	} catch (IOException | ParseException | URISyntaxException e) {
	 logger.error("Manual Fussball.de match update failed after {} ms", System.currentTimeMillis() - startedAt, e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @PostMapping(value = "/preview/men/matchday", produces = MediaType.IMAGE_PNG_VALUE)
 public ResponseEntity<byte[]> previewMenMatchday(@RequestParam("image") MultipartFile image) {
	return createUploadedPreviewResponse("matchday", image, mc::createPreview);
 }

 @PostMapping(value = "/preview/men/result", produces = MediaType.IMAGE_PNG_VALUE)
 public ResponseEntity<byte[]> previewMenResult(@RequestParam("image") MultipartFile image) {
	return createUploadedPreviewResponse("result", image, rc::createPreview);
 }

 private ResponseEntity<byte[]> createUploadedPreviewResponse(String previewType, MultipartFile image, PreviewRenderer renderer) {
	if (image.isEmpty()) {
	 return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
	}
	try {
	 BufferedImage background = Helper.readImage(image.getInputStream());
	 if (background == null) {
		return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
	 }
	 return createPreviewResponse(previewType, () -> renderer.render(background));
	} catch (IOException e) {
	 logger.error("Could not read men {} preview background", previewType, e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 private ResponseEntity<byte[]> createPreviewResponse(String previewType, PreviewImageSupplier supplier) {
	try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
	 ImageIO.write(Helper.scaleToPreview(supplier.get()), "png", output);
	 return ResponseEntity.ok()
			 .cacheControl(CacheControl.noStore())
			 .contentType(MediaType.IMAGE_PNG)
			 .body(output.toByteArray());
	} catch (IOException e) {
	 logger.error("Could not create men {} preview", previewType, e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @FunctionalInterface
 private interface PreviewImageSupplier {
	BufferedImage get() throws IOException;
 }

 @FunctionalInterface
 private interface PreviewRenderer {
	BufferedImage render(BufferedImage background) throws IOException;
 }

 private Path resolveDownloadFile(Path baseDir, String pathName, String fileName) throws IOException {
	String safePath = pathName != null ? pathName.replaceAll("[^a-zA-Z0-9._-]", "_") : "";
	String safeFile = fileName != null ? fileName.replaceAll("[^a-zA-Z0-9._-]", "_") : "";
	Path resolved = baseDir.resolve(safePath).resolve(safeFile).normalize();
	if (!resolved.startsWith(baseDir)) {
		throw new SecurityException("Path traversal attempt detected");
	}
	if (!Files.exists(resolved) || !Files.isRegularFile(resolved)) {
		throw new FileNotFoundException("File not found: " + fileName);
	}
	return resolved;
 }

 @GetMapping(value = "/download/{pathName}/{fileName:.+}", produces = MediaType.IMAGE_PNG_VALUE)
 public @ResponseBody byte[] downloadMenFile(@PathVariable String pathName, @PathVariable String fileName) throws IOException {
	Path baseDir = Paths.get("src/main/resources/save").toAbsolutePath().normalize();
	Path filePath = resolveDownloadFile(baseDir, pathName, fileName);
	logger.debug("Downloading men file '{}'", filePath);
	return Files.readAllBytes(filePath);
 }

 @GetMapping(value = "/download/youth/{pathName}/{fileName:.+}", produces = MediaType.IMAGE_PNG_VALUE)
 public @ResponseBody byte[] downloadYouthFile(@PathVariable String pathName, @PathVariable String fileName) throws IOException {
	Path baseDir = Paths.get("src/main/resources/save/youth").toAbsolutePath().normalize();
	Path filePath = resolveDownloadFile(baseDir, pathName, fileName);
	logger.debug("Downloading youth file '{}'", filePath);
	return Files.readAllBytes(filePath);
 }
  
  @GetMapping(value = "/download/score/{pathName}/{fileName:.+}", produces = MediaType.IMAGE_PNG_VALUE)
  public @ResponseBody byte[] downloadScoreFile(@PathVariable String pathName, @PathVariable String fileName) throws IOException {
    Path baseDir = Paths.get("src/main/resources/save").toAbsolutePath().normalize();
    Path filePath = resolveDownloadFile(baseDir, pathName, fileName);
    logger.debug("Downloading men score file '{}'", filePath);
    return Files.readAllBytes(filePath);
  }
  
  @SuppressFBWarnings(value = "NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE", justification = "Directory is known to exist or handled elsewhere")
 @GetMapping(value = "/zip-download/{dir}", produces = "application/zip")
 public void zipDownload(@PathVariable String dir, HttpServletResponse res) throws IOException {
	logger.info("ZIP download requested for result directory '{}'", dir);
	String safeDir = dir != null ? dir.replaceAll("[^a-zA-Z0-9._-]", "_") : "";
	Path baseDir = Paths.get("src/main/resources/save").toAbsolutePath().normalize();
	Path directoryPath = baseDir.resolve(safeDir).resolve("Bilder").normalize();
	if (!directoryPath.startsWith(baseDir)) {
		res.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid directory");
		return;
	}
	File directory = directoryPath.toFile();
	if (directory.exists() && directory.isDirectory()) {
	 File[] fileList = directory.listFiles(File::isFile);
	 if (fileList != null && fileList.length != 0) {
		res.setStatus(HttpServletResponse.SC_OK);
		res.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
						.filename(safeDir + ".zip", StandardCharsets.UTF_8)
						.build()
						.toString());
		try (ZipOutputStream zipOS = new ZipOutputStream(res.getOutputStream())) {
		 for (File f : fileList) {
			FileSystemResource fsRes = new FileSystemResource(f);
			
			ZipEntry zip = new ZipEntry(fsRes.getFilename());
			zip.setSize(fsRes.contentLength());
			zipOS.putNextEntry(zip);
			
			try (InputStream input = fsRes.getInputStream()) {
			 StreamUtils.copy(input, zipOS);
			}
			zipOS.closeEntry();
		 }
		 zipOS.finish();
		}
	 }
	}
 }

 @SuppressFBWarnings(value = "SIC_INNER_SHOULD_BE_STATIC_ANON", justification = "Anonymous TypeReference is standard Jackson pattern")
 @RequestMapping("/updateClub")
 public ResponseEntity<String> updateClub(@RequestParam("club") String currentClub, @RequestParam("newClubName") String newClub) {
	try {
	 logger.info("Renaming club '{}' to '{}'", currentClub, newClub);
	 Map<String, Map<String, Object>> allClubs = OBJECT_MAPPER.readValue(new File("src/main/resources/templates/clubs.json"), new TypeReference<>() {
	 });
	 Map<String, Object> clubData = allClubs.get(currentClub);
	 if (clubData == null) {
		logger.warn("Cannot rename unknown club '{}'", currentClub);
		return new ResponseEntity<>(HttpStatus.NOT_FOUND);
	 }
	 if (!currentClub.equals(newClub) && allClubs.containsKey(newClub)) {
		logger.warn("Cannot rename club '{}' because '{}' already exists", currentClub, newClub);
		return new ResponseEntity<>(HttpStatus.CONFLICT);
	 }
	 Path logosDir = Paths.get("src/main/resources/pictures/teamlogos").toAbsolutePath().normalize();
	 String oldLogoName = clubData.get("fileName").toString().replaceAll("[^a-zA-Z0-9._-]", "");
	 String newClubLogoName = newClub.replaceAll("[^a-zA-Z0-9._-]", "_");
	 Path oldLogoPath = logosDir.resolve(oldLogoName + ".png").normalize();
	 Path newLogoPath = logosDir.resolve(newClubLogoName + ".png").normalize();
	 if (!oldLogoPath.startsWith(logosDir) || !newLogoPath.startsWith(logosDir)) {
		return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
	 }
	 Files.move(oldLogoPath, newLogoPath, StandardCopyOption.REPLACE_EXISTING);
	 clubData.put("fileName", newClubLogoName);
	 allClubs.remove(currentClub);
	 allClubs.put(newClub, clubData);
	 OBJECT_MAPPER.writeValue(new File("src/main/resources/templates/clubs.json"), allClubs);
	 logger.info("Club '{}' renamed to '{}'", currentClub, newClub);
	 return new ResponseEntity<>(HttpStatus.OK);
	} catch (IOException e) {
	 logger.error("Could not rename club '{}' to '{}'", currentClub, newClub, e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @SuppressFBWarnings(value = "SIC_INNER_SHOULD_BE_STATIC_ANON", justification = "Anonymous TypeReference is standard Jackson pattern")
 @DeleteMapping("/deleteClub")
 public ResponseEntity<String> deleteClub(@RequestParam("club") String currentClub) {
	try {
	 logger.info("Deleting club '{}'", currentClub);
	 File clubsFile = new File("src/main/resources/templates/clubs.json");
	 Map<String, Map<String, Object>> allClubs = OBJECT_MAPPER.readValue(clubsFile, new TypeReference<>() {
	 });
	 Map<String, Object> removedClub = allClubs.remove(currentClub);
	 if (removedClub == null) {
		logger.warn("Cannot delete unknown club '{}'", currentClub);
		return new ResponseEntity<>(HttpStatus.NOT_FOUND);
	 }
	 OBJECT_MAPPER.writeValue(clubsFile, allClubs);
	 Path logosDir = Paths.get("src/main/resources/pictures/teamlogos").toAbsolutePath().normalize();
	 String safeLogoName = removedClub.get("fileName").toString().replaceAll("[^a-zA-Z0-9._-]", "");
	 Path clubLogo = logosDir.resolve(safeLogoName + ".png").normalize();
	 boolean logoDeleted = false;
	 if (clubLogo.startsWith(logosDir)) {
		logoDeleted = Files.deleteIfExists(clubLogo);
	 }
	 logger.info("Club '{}' deleted; logoDeleted={}", currentClub, logoDeleted);
	 return new ResponseEntity<>(HttpStatus.OK);
	} catch (IOException e) {
	 logger.error("Could not delete club '{}'", currentClub, e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @PostMapping("/postMatchMen")
 public ResponseEntity<String> postMatchMen(
		 @RequestParam("match") String matchJson,
		 @RequestParam(value = "image", required = false) MultipartFile image,
		 @RequestParam(value = "venue", required = false) String venue) {
	try {
	 JSONObject matchData = (JSONObject) new JSONParser().parse(matchJson);
	 GameModel match = new GameModel(matchData, stringValue(matchData.get("team")));
	 logger.info("Creating men matchday preview: team={}, date={}, competition={}", match.getTeam(), match.getSaveGameDate(), match.getCompetition());
	 BufferedImage userImage = null;
	 if (image != null && !image.isEmpty()) {
		 userImage = Helper.readImage(image.getInputStream());
	 }
	 String result = mc.createMatch(match, userImage, venue);
	 logger.info("Men matchday preview created at '{}'", result);
	 String safeResult = result != null ? result.replaceAll("[^a-zA-Z0-9._-]", "_") : "";
	 return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(safeResult);
	} catch (IOException | ParseException e) {
	 logger.error("Could not create men matchday preview", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @GetMapping("/getTeamData")
 public ResponseEntity<JSONObject> getTeamData() {
	try {
	 JSONObject obj = (JSONObject) readJsonFile("teamInfo.json");
	 logger.debug("Loaded configuration for {} teams", obj.size());
	 return new ResponseEntity<>(obj, HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not load teamInfo.json", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @PostMapping("/updateTeamInfo")
 public ResponseEntity<String> updateTeamInfo(@RequestBody Map<String, Map<String, String>> teamData) {
	logger.info("Updating configuration for {} teams", teamData != null ? teamData.size() : 0);
	if (!isValidTeamData(teamData)) {
	 logger.warn("Rejected invalid team configuration");
	 return new ResponseEntity<>("Invalid team data", HttpStatus.BAD_REQUEST);
	}
	try {
	 OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File("src/main/resources/templates/teamInfo.json"), teamData);
	 logger.info("Team configuration updated successfully");
	 return new ResponseEntity<>("Success", HttpStatus.OK);
	} catch (IOException e) {
	 logger.error("Could not update teamInfo.json", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 public String getDefaultMenTrainer() {
	try {
	 JSONObject teams = (JSONObject) readJsonFile("teamInfo.json");
	 JSONObject firstTeam = (JSONObject) teams.get("1");
	 Object trainer = firstTeam != null ? firstTeam.get("head-coach") : null;
	 return trainer != null ? trainer.toString() : "";
	} catch (IOException | ParseException e) {
	 logger.error("Could not load head coach from teamInfo.json", e);
	 return "";
	}
 }

 private boolean isValidPlayersData(Map<String, Object> playersData) {
	if (playersData == null || !(playersData.get("players") instanceof List<?> players)) {
	 return false;
	}
	for (Object entry : players) {
	 if (!(entry instanceof Map<?, ?> player)) {
		return false;
	 }
	 Object number = player.get("number");
	 if (number == null || !Helper.isNumeric(number.toString()) || number.toString().isBlank()) {
		return false;
	 }
	 Object name = player.get("name");
	 if (name == null || name.toString().isBlank()) {
		return false;
	 }
	}
	return true;
 }

 private boolean isValidTeamData(Map<String, Map<String, String>> teamData) {
	if (teamData == null || teamData.isEmpty()) {
	 return false;
	}
	for (Map.Entry<String, Map<String, String>> entry : teamData.entrySet()) {
	 Map<String, String> team = entry.getValue();
	 if (!entry.getKey().matches("[A-Za-z0-9_-]{1,10}") || team == null
					 || team.get("club-id") == null || team.get("club-id").isBlank()
					 || team.get("default-place") == null || team.get("default-place").isBlank()
					 || team.get("category") != null && !team.get("category").matches("men|youth")) {
		return false;
	 }
	}
	return true;
 }

 @RequestMapping("/getAllTeams")
 public ResponseEntity<ArrayList<String>> getAllTeams() {
	try {
	 ArrayList<String> result = new ArrayList<>();
	 JSONObject obj = (JSONObject) readJsonFile("clubs.json");
	 for (Object key : obj.keySet()) {
		result.add(key.toString());
	 }
	 Collections.sort(result);
	 logger.debug("Loaded {} configured clubs", result.size());
	 return new ResponseEntity<>(result, HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not load clubs.json", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @SuppressWarnings("unchecked")
 @GetMapping("/getPlayers")
 public ResponseEntity<JSONObject> getPlayers(@RequestParam(value = "firstTeam", required = false) Boolean firstTeam) {
	try {
	 JSONObject result = (JSONObject) readJsonFile("players.json");
	 if (result != null && result.get("players") instanceof JSONArray arr) {
		for (Object o : arr) {
		 if (o instanceof JSONObject p) {
			PlayerModel pm = parsePlayerModel(p);
			p.put("resolvedImageFile", getPlayerImageService().resolveImageFileName(pm));
		 }
		}
		if (Boolean.TRUE.equals(firstTeam)) {
			JSONArray filtered = new JSONArray();
			for (Object o : arr) {
			 if (o instanceof JSONObject p) {
				Object ft = p.get("firstTeam");
				if (ft == null || Boolean.parseBoolean(ft.toString())) {
				 filtered.add(p);
				}
			 }
			}
			JSONObject filteredResult = new JSONObject();
			filteredResult.put("players", filtered);
			logger.debug("Loaded {} first team players", filtered.size());
			return new ResponseEntity<>(filteredResult, HttpStatus.OK);
		}
	 }
	 logger.debug("Loaded players list");
	 return new ResponseEntity<>(result, HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not load players.json", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @SuppressWarnings("unchecked")
 @PostMapping(value = "/savePlayer", consumes = MediaType.APPLICATION_JSON_VALUE)
 public ResponseEntity<String> savePlayer(@RequestBody Map<String, Object> playerData) {
	try {
		Object idObj = playerData.get("id");
		Integer id = null;
		if (idObj != null && !idObj.toString().isBlank()) {
			try {
				id = Integer.parseInt(idObj.toString());
			} catch (NumberFormatException ignored) {}
		}
		Object numberObj = playerData.get("number");
		Object nameObj = playerData.get("name");
		if (numberObj == null || !Helper.isNumeric(numberObj.toString()) || nameObj == null || nameObj.toString().isBlank()) {
			return new ResponseEntity<>("Invalid player data", HttpStatus.BAD_REQUEST);
		}
		int number = Integer.parseInt(numberObj.toString());
		String name = nameObj.toString().trim();
		Object nicknameObj = playerData.get("nickname") != null ? playerData.get("nickname") : playerData.get("spitzname");
		String nickname = nicknameObj != null ? nicknameObj.toString().trim() : "";
		String birthday = playerData.get("birthday") != null ? playerData.get("birthday").toString().trim() : "";
		Object firstTeamObj = playerData.get("firstTeam");
		boolean firstTeam = firstTeamObj == null || Boolean.parseBoolean(firstTeamObj.toString());
		Object secondTeamObj = playerData.get("secondTeam");
		boolean secondTeam = secondTeamObj != null && Boolean.parseBoolean(secondTeamObj.toString());
		Object imageFileObj = playerData.get("imageFile");
		String imageFile = imageFileObj != null ? imageFileObj.toString().trim() : "";

		return savePlayerInternal(id, number, name, nickname, birthday, firstTeam, secondTeam, imageFile, null, null);
	} catch (Exception e) {
		logger.error("Could not save player from json", e);
		return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @SuppressWarnings("unchecked")
 @PostMapping(value = "/savePlayer", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
 public ResponseEntity<String> savePlayerMultipart(
		 @RequestParam(value = "id", required = false) Integer id,
		 @RequestParam("number") int number,
		 @RequestParam("name") String name,
		 @RequestParam(value = "nickname", required = false) String nickname,
		 @RequestParam(value = "birthday", required = false) String birthday,
		 @RequestParam(value = "firstTeam", required = false) Boolean firstTeam,
		 @RequestParam(value = "secondTeam", required = false) Boolean secondTeam,
		 @RequestParam(value = "imageFile", required = false) String imageFile,
		 @RequestParam(value = "frontalFile", required = false) MultipartFile frontalFile,
		 @RequestParam(value = "seitlichFile", required = false) MultipartFile seitlichFile
 ) {
	return savePlayerInternal(id, number, name, nickname, birthday, firstTeam != null ? firstTeam : true, Boolean.TRUE.equals(secondTeam), imageFile, frontalFile, seitlichFile);
 }

 @SuppressWarnings("unchecked")
 private ResponseEntity<String> savePlayerInternal(
		 Integer id,
		 int number,
		 String name,
		 String nickname,
		 String birthday,
		 boolean firstTeam,
		 boolean secondTeam,
		 String imageFile,
		 MultipartFile frontalFile,
		 MultipartFile seitlichFile
 ) {
	try {
		if (name == null || name.isBlank()) {
			return new ResponseEntity<>("Invalid player data", HttpStatus.BAD_REQUEST);
		}
		if (number < 1 || number > 99) {
			return new ResponseEntity<>("Invalid player number", HttpStatus.BAD_REQUEST);
		}
		name = name.trim();
		String nick = nickname != null ? nickname.trim() : "";
		String bday = birthday != null ? birthday.trim() : "";
		String img = imageFile != null ? imageFile.trim() : "";

		JSONObject root = (JSONObject) readJsonFile("players.json");
		if (root == null) {
			root = new JSONObject();
		}
		JSONArray players = root.get("players") instanceof JSONArray ? (JSONArray) root.get("players") : new JSONArray();

		JSONObject targetPlayer = null;
		if (id != null) {
			for (Object o : players) {
				if (o instanceof JSONObject p && p.get("id") != null) {
					try {
						if (Integer.parseInt(p.get("id").toString()) == id) {
							targetPlayer = p;
							break;
						}
					} catch (NumberFormatException ignored) {}
				}
			}
			if (targetPlayer == null) {
				return new ResponseEntity<>("Player not found", HttpStatus.NOT_FOUND);
			}
		} else {
			int maxId = 0;
			for (Object o : players) {
				if (o instanceof JSONObject p && p.get("id") != null) {
					try {
						int cur = Integer.parseInt(p.get("id").toString());
						if (cur > maxId) {
							maxId = cur;
						}
					} catch (NumberFormatException ignored) {}
				}
			}
			targetPlayer = new JSONObject();
			id = maxId + 1;
			targetPlayer.put("id", id);
			players.add(targetPlayer);
		}

		targetPlayer.put("number", number);
		targetPlayer.put("name", name);
		if (!nick.isBlank()) {
			targetPlayer.put("nickname", nick);
		} else {
			targetPlayer.remove("nickname");
		}
		targetPlayer.put("birthday", bday);
		targetPlayer.put("firstTeam", firstTeam);
		targetPlayer.put("secondTeam", secondTeam);
		if (!img.isBlank()) {
			targetPlayer.put("imageFile", img);
		}

		// Handle photo uploads (Frontal & Seitlich)
		processPlayerPhotoUploads(name, frontalFile, seitlichFile, targetPlayer);

		root.put("players", players);
		OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File("src/main/resources/templates/players.json"), root);
		logger.info("Player saved successfully: id={}, name={}", id, name);
		return new ResponseEntity<>("Success", HttpStatus.OK);
	} catch (IOException | ParseException e) {
		logger.error("Could not save player internal", e);
		return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 private void processPlayerPhotoUploads(String playerName, MultipartFile frontalFile, MultipartFile seitlichFile, JSONObject playerJson) {
	String cleanName = sanitizePlayerFileName(playerName);
	Path playersDir = Paths.get("src/main/resources/pictures/players").toAbsolutePath().normalize();
	if (!Files.exists(playersDir)) {
		try {
			Files.createDirectories(playersDir);
		} catch (IOException e) {
			logger.error("Could not create players directory {}", playersDir, e);
		}
	}

	// 1. Seitlich (für Geburtstag)
	if (seitlichFile != null && !seitlichFile.isEmpty()) {
		try {
			String ext = getFileExtension(seitlichFile.getOriginalFilename(), ".png");
			String seitlichLocalName = cleanName + ext;
			Path localSeitlichPath = playersDir.resolve(seitlichLocalName).normalize();
			if (!localSeitlichPath.startsWith(playersDir)) {
				throw new SecurityException("Invalid path for player image");
			}
			try (InputStream in = seitlichFile.getInputStream()) {
				Files.copy(in, localSeitlichPath, StandardCopyOption.REPLACE_EXISTING);
			}
			logger.info("Saved local seitlich player photo to {}", localSeitlichPath.toAbsolutePath());

			playerJson.put("seitlichImageFile", seitlichLocalName);
			playerJson.put("imageFile", seitlichLocalName);

			// Upload to Google Drive (Folder Seitlich: 1qUvNVc4XM5AXbA9iKK0a8hi4qhPr5kRh)
			String driveId = getGoogleDriveService().uploadFileToFolderId(localSeitlichPath.toFile(), GoogleDriveService.FOLDER_SEITLICH_ID, seitlichLocalName);
			if (driveId != null) {
				playerJson.put("seitlichDriveId", driveId);
			}
		} catch (IOException | RuntimeException e) {
			logger.error("Could not process seitlich photo upload for player {}", playerName, e);
		}
	}

	// 2. Frontal
	if (frontalFile != null && !frontalFile.isEmpty()) {
		try {
			String ext = getFileExtension(frontalFile.getOriginalFilename(), ".png");
			String frontalLocalName = cleanName + "_frontal" + ext;
			Path localFrontalPath = playersDir.resolve(frontalLocalName).normalize();
			if (!localFrontalPath.startsWith(playersDir)) {
				throw new SecurityException("Invalid path for player image");
			}
			try (InputStream in = frontalFile.getInputStream()) {
				Files.copy(in, localFrontalPath, StandardCopyOption.REPLACE_EXISTING);
			}
			logger.info("Saved local frontal player photo to {}", localFrontalPath.toAbsolutePath());

			playerJson.put("frontalImageFile", frontalLocalName);

			// Upload to Google Drive (Folder Frontal: 13LlItQJV3BhqqVOG760cZNG9Zj2tNINu)
			String driveFileName = cleanName + ext;
			String driveId = getGoogleDriveService().uploadFileToFolderId(localFrontalPath.toFile(), GoogleDriveService.FOLDER_FRONTAL_ID, driveFileName);
			if (driveId != null) {
				playerJson.put("frontalDriveId", driveId);
			}
		} catch (IOException | RuntimeException e) {
			logger.error("Could not process frontal photo upload for player {}", playerName, e);
		}
	}
 }

 private String sanitizePlayerFileName(String playerName) {
	if (playerName == null || playerName.isBlank()) {
		return "UnknownPlayer";
	}
	String[] parts = playerName.trim().split("\\s+");
	String firstName = parts[0];
	String lastName = parts.length > 1 ? parts[parts.length - 1] : "";
	String result = lastName + firstName;
	result = result.replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")
			.replace("Ä", "Ae").replace("Ö", "Oe").replace("Ü", "Ue")
			.replace("ß", "ss").replaceAll("[^a-zA-Z0-9]", "");
	return result.isBlank() ? "Player" : result;
 }

 private String getFileExtension(String filename, String defaultExt) {
	if (filename == null || filename.lastIndexOf('.') == -1) {
		return defaultExt;
	}
	String ext = filename.substring(filename.lastIndexOf('.')).toLowerCase(Locale.ROOT);
	if (".png".equals(ext) || ".jpg".equals(ext) || ".jpeg".equals(ext)) {
		return ext;
	}
	return defaultExt;
 }

 @SuppressWarnings("unchecked")
 @DeleteMapping("/deletePlayer/{id}")
 public ResponseEntity<String> deletePlayer(@PathVariable("id") int id) {
	try {
		PlayerModel player = findPlayerById(id);
		if (player != null) {
			try {
				getGoogleDriveService().deletePlayerImages(
						player.getName(),
						player.getFrontalDriveId(),
						player.getSeitlichDriveId(),
						player.getFrontalImageFile(),
						player.getSeitlichImageFile()
				);
			} catch (Exception e) {
				logger.warn("Could not delete player images from Google Drive for player {}", player.getName(), e);
			}
			deleteLocalPlayerImages(player);
		}

		JSONObject root = (JSONObject) readJsonFile("players.json");
		if (root == null || !(root.get("players") instanceof JSONArray players)) {
			return new ResponseEntity<>("Player not found", HttpStatus.NOT_FOUND);
		}
		boolean removed = false;
		Iterator<?> iterator = players.iterator();
		while (iterator.hasNext()) {
			Object o = iterator.next();
			if (o instanceof JSONObject p && p.get("id") != null) {
				try {
					if (Integer.parseInt(p.get("id").toString()) == id) {
						iterator.remove();
						removed = true;
						break;
					}
				} catch (NumberFormatException ignored) {}
			}
		}
		if (!removed) {
			return new ResponseEntity<>("Player not found", HttpStatus.NOT_FOUND);
		}
		root.put("players", players);
		OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File("src/main/resources/templates/players.json"), root);
		logger.info("Player {} deleted successfully", id);
		return new ResponseEntity<>("Success", HttpStatus.OK);
	} catch (IOException | ParseException e) {
		logger.error("Could not delete player {}", id, e);
		return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 private void deleteLocalPlayerImages(PlayerModel player) {
	if (player == null) return;
	Path playersDir = Paths.get("src/main/resources/pictures/players");
	if (!Files.exists(playersDir)) return;
	List<String> toDelete = new ArrayList<>();
	if (player.getFrontalImageFile() != null) toDelete.add(player.getFrontalImageFile());
	if (player.getSeitlichImageFile() != null) toDelete.add(player.getSeitlichImageFile());
	if (player.getImageFile() != null) toDelete.add(player.getImageFile());
	String resolved = getPlayerImageService().resolveImageFileName(player);
	if (resolved != null) toDelete.add(resolved);
	for (String fn : toDelete) {
		try {
			Path p = playersDir.resolve(fn);
			if (Files.exists(p)) {
				Files.deleteIfExists(p);
				logger.info("Deleted local player image {}", fn);
			}
		} catch (IOException e) {
			logger.warn("Could not delete local player image {}", fn, e);
		}
	}
 }

 @PostMapping("/updatePlayers")
 public ResponseEntity<String> updatePlayers(@RequestBody Map<String, Object> playersData) {
	logger.info("Updating players list");
	if (!isValidPlayersData(playersData)) {
	 logger.warn("Rejected invalid players data");
	 return new ResponseEntity<>("Invalid players data", HttpStatus.BAD_REQUEST);
	}
	try {
	 OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File("src/main/resources/templates/players.json"), playersData);
	 logger.info("Players list updated successfully");
	 return new ResponseEntity<>("Success", HttpStatus.OK);
	} catch (IOException e) {
	 logger.error("Could not update players.json", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @PostMapping("/postMenLineup")
 public ResponseEntity<String> postMenLineup(
		 @RequestParam("match") String matchJson,
		 @RequestParam("players") String playersJson,
		 @RequestParam(value = "trainer", required = false) String trainer) {
	try {
	 logger.info("Creating men lineup image");
	 String savePath = lineupCreator.createLineup(matchJson, playersJson, trainer);
	 if (savePath == null) {
		return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	 }
	 return new ResponseEntity<>(savePath, HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not create men lineup image", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @SuppressWarnings("unchecked")
 @GetMapping("/getAllMenMatches")
 public ResponseEntity<JSONArray> getAllMenMatches(@RequestParam(value = "team", required = false) String team) {
	try {
	 JSONArray arr = (JSONArray) readJsonFile("men-games.json");
	 if (team != null && !team.isBlank()) {
		JSONArray filtered = new JSONArray();
		for (Object obj : arr) {
		 if (obj instanceof JSONObject game) {
			Object teamVal = game.get("team");
			if (teamVal != null && team.equals(teamVal.toString())) {
			 filtered.add(game);
			}
		 }
		}
		logger.debug("Loaded {} pending men matches for team '{}'", filtered.size(), team);
		return new ResponseEntity<>(filtered, HttpStatus.OK);
	 }
	 logger.debug("Loaded {} pending men matches", arr.size());
	 return new ResponseEntity<>(arr, HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not load men-games.json", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @RequestMapping("/deleteMatchEntry")
 public ResponseEntity<?> deleteYouthMatchEntry(@RequestParam("game") String match, @RequestParam("team") String team) {
	try {
	 String safeTeam = team != null ? team.replaceAll("[^a-zA-Z0-9_-]", "") : "";
	 logger.info("Deleting pending match from '{}-games.json'", safeTeam);
	 JSONObject m = Helper.parser(match);
	 Helper.deleteTempTxt(m, safeTeam + "-games");
	 logger.info("Pending match deleted from '{}-games.json'", safeTeam);
	 return new ResponseEntity<>(HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not delete pending match from '{}-games.json'", team, e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @GetMapping("/getMenMatchDetails")
 public ResponseEntity<JSONObject> getMenMatchDetails(@RequestParam("match") String match) {
	try {
	 JSONObject game = (JSONObject) new JSONParser().parse(match);
	 logger.debug("Loading Fussball.de details for game URL '{}'", game.get("gameUrl"));
	 return new ResponseEntity<>(rc.getMatchDetails(game), HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not load men match details", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @RequestMapping("/postMenMatchResult")
 public ResponseEntity<?> postMenMatchResult(@RequestParam("match") String match) {
	try {
	 logger.info("Creating men result package");
	 JSONParser jp = new JSONParser();
	 JSONObject result = rc.createResult((JSONObject) jp.parse(match));
	 logger.info("Men result package created at '{}'", result.get("fileDir"));
	 return new ResponseEntity<>(result, HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not create men result package", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	} finally {
	 rc = new ResultCreator();
	}
 }
  
  @PostMapping("/postMenHalftime")
  public ResponseEntity<?> postMenHalftime(@RequestParam("match") String match,
                                           @RequestParam("score") String score) {
    return postMenScore(match, score, true);
  }
  
  @PostMapping("/postMenFinish")
  public ResponseEntity<?> postMenFinish(@RequestParam("match") String match,
                                         @RequestParam("score") String score) {
    return postMenScore(match, score, false);
  }
  
  @SuppressWarnings("unchecked")
  private ResponseEntity<?> postMenScore(String match, String score, boolean halftime) {
    try {
      JSONObject matchJson = (JSONObject) new JSONParser().parse(match);
      if (matchJson.get("gameDate") == null && matchJson.get("matchDate") != null) {
        matchJson.put("gameDate", matchJson.get("matchDate"));
      }
      if (matchJson.get("homeTeam") == null && matchJson.get("homeClub") != null) {
        matchJson.put("homeTeam", matchJson.get("homeClub"));
      }
      if (matchJson.get("awayTeam") == null && matchJson.get("awayClub") != null) {
        matchJson.put("awayTeam", matchJson.get("awayClub"));
      }
      GameModel game = new GameModel(matchJson, stringValue(matchJson.get("team")));
      String imagePath = sc.createScore(game, score, halftime);
      Map<String, String> result = new HashMap<>();
      result.put("fileDir", game.getSavePath());
      result.put("fileName", halftime ? "Halbzeit.png" : "Endstand.png");
      logger.info("Men {} score image created at '{}'", halftime ? "halftime" : "finish", imagePath);
      return new ResponseEntity<>(result, HttpStatus.OK);
    } catch (IOException | ParseException e) {
      logger.error("Could not create men score images", e);
      return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
    }
  }
  
 @PostMapping("/resetMenMatchPictures")
 public ResponseEntity<HttpStatus> resetMenMatchPictures() {
	rc = new ResultCreator();
	logger.info("Reset buffered men result images");
	return new ResponseEntity<>(HttpStatus.OK);
 }

  @RequestMapping("/sendMenMatchPicture")
 public ResponseEntity<HttpStatus> sendMenMatchPicure(@RequestParam("coords") String coords, @RequestParam("file") MultipartFile file) {
	try {
	 logger.info("Processing men result image upload: size={} bytes, contentType={}", file.getSize(), file.getContentType());
	 JavaType coordsType = OBJECT_MAPPER.getTypeFactory().constructMapType(HashMap.class, String.class, Object.class);
	 Map<String, Object> c = OBJECT_MAPPER.readValue(coords, coordsType);
	 rc.savePicture(c, file);
	 logger.debug("Men result image upload processed successfully");
	 return new ResponseEntity<>(HttpStatus.OK);
	} catch (IOException e) {
	 logger.error("Could not process men result image upload", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @SuppressFBWarnings(value = "SIC_INNER_SHOULD_BE_STATIC_ANON", justification = "Anonymous TypeReference is standard Jackson pattern")
 @RequestMapping("/postNewTeam")
 public ResponseEntity<String> postNewTeam(@RequestParam("club") String club, @RequestParam("place") String place, @RequestParam("insta1") String instaAcc1, @RequestParam("insta2") String instaAcc2, @RequestParam("file") MultipartFile clubLogo) {
	try {
	 logger.info("Creating club '{}': place={}, logoSize={} bytes", club, place, clubLogo.getSize());
	 Map<String, Map<String, Object>> obj = OBJECT_MAPPER.readValue(new File("src/main/resources/templates/clubs.json"), new TypeReference<>() {
	 });
	 if (obj.containsKey(club)) {
		logger.warn("Cannot create club '{}' because it already exists", club);
		return new ResponseEntity<>("Object already found", HttpStatus.CONFLICT);
	 }
	 String logoName = club.replaceAll("\\W", "_");
	 Map<String, Object> newTeam = new HashMap<>();
	 newTeam.put("fileName", logoName);
	 newTeam.put("place", place);
	 newTeam.put("insta_acc", instaAcc1);
	 newTeam.put("insta_acc2", instaAcc2);
	 obj.put(club, newTeam);
	 BufferedImage img;
	 try (InputStream input = clubLogo.getInputStream()) {
		img = ImageIO.read(input);
	 }
	 if (img == null) {
		logger.warn("Rejected unsupported logo image for club '{}'", club);
		return new ResponseEntity<>("Invalid image", HttpStatus.BAD_REQUEST);
	 }
	 File saveLogo = new File("src/main/resources/pictures/teamlogos/" + logoName + ".png");
	 ImageIO.write(img, "png", saveLogo);
	 OBJECT_MAPPER.writeValue(new File("src/main/resources/templates/clubs.json"), obj);
	 logger.info("Club '{}' created with logo '{}'", club, saveLogo.getName());
	 return new ResponseEntity<>("Success", HttpStatus.OK);
	} catch (IOException e) {
	 logger.error("Could not create club '{}'", club, e);
	 return new ResponseEntity<>("Error", HttpStatus.BAD_GATEWAY);
	}
 }

 @RequestMapping("/postMatchFilesYouth")
 public ResponseEntity<?> postMatchFilesYouth(@RequestBody List<Map<String, Object>> matchList) {
	try {
	 ArrayList<GameModel> mmArr = new ArrayList<>();
	 for (Map<String, Object> m : matchList) {
		mmArr.add(new GameModel(new JSONObject(m), stringValue(m.get("team"))));
	 }
	 logger.info("Creating youth matchday package for {} matches", mmArr.size());
	 Map<String, Integer> result = msc.createMatches(mmArr);
	 logger.info("Youth matchday package created: {}", result);
	 return new ResponseEntity<>(result, HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not create youth matchday package for {} matches", matchList.size(), e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @RequestMapping("/getAllYouthMatches")
 public ResponseEntity<JSONArray> getAllYouthMatches() {
	try {
	 JSONArray arr = (JSONArray) readJsonFile("youth-games.json");
	 logger.debug("Loaded {} pending youth matches", arr.size());
	 return new ResponseEntity<>(arr, HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not load youth-games.json", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @RequestMapping("/postYouthResults")
 public ResponseEntity<?> postYouthResult(@RequestBody List<Map<String, Object>> resultList) {
	try {
	 ArrayList<ResultModel> rmArr = new ArrayList<>();
	 for (Map<String, Object> m : resultList) {
		Object idValue = m.get("id");
		JSONObject id = idValue instanceof Map ? new JSONObject((Map<?, ?>) idValue) : new JSONObject();
		rmArr.add(new ResultModel(id, stringValue(m.get("text"))));
	 }
	 logger.info("Creating youth result package for {} games", rmArr.size());
	 Map<String, Integer> result = rsc.createResults(rmArr);
	 logger.info("Youth result package created: {}", result);
	 return new ResponseEntity<>(result, HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not create youth result package for {} games", resultList.size(), e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 private static String stringValue(Object value) {
	return value != null ? value.toString() : null;
 }

 private Object readJsonFile(String fileName) throws IOException, ParseException {
	Path path = Paths.get("src/main/resources/templates", fileName);
	try (InputStreamReader reader = new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8)) {
	 return new JSONParser().parse(reader);
	}
 }

 @GetMapping("/getFonts")
 public ResponseEntity<List<String>> getFonts() {
	List<String> fonts = FontRegistry.refreshAvailableFamilies();
	logger.debug("Loaded {} available font families", fonts.size());
	return new ResponseEntity<>(fonts, HttpStatus.OK);
 }

 @GetMapping(value = "/getFontPreview", produces = MediaType.IMAGE_PNG_VALUE)
 public ResponseEntity<byte[]> getFontPreview(@RequestParam("family") String family,
					@RequestParam(value = "text", required = false) String text,
					@RequestParam(value = "style", defaultValue = "plain") String fontStyle) {
	try {
	 String previewText = text != null && text.length() > 80 ? text.substring(0, 80) : text;
	 int style = switch (fontStyle) {
		case "bold" -> Font.BOLD;
		case "italic" -> Font.ITALIC;
		case "bold-italic" -> Font.BOLD | Font.ITALIC;
		default -> Font.PLAIN;
	 };
	 return new ResponseEntity<>(FontRegistry.createPreview(family, previewText, style), HttpStatus.OK);
	} catch (IOException e) {
	 logger.error("Could not render font preview: family={}, style={}", family, fontStyle, e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @GetMapping("/getCoordinates")
 public ResponseEntity<JSONObject> getCoordinates() {
	try {
	 JSONObject obj = (JSONObject) readJsonFile("coordinates.json");
	 Object blocks = obj.get("coordinates");
	 logger.debug("Loaded coordinate configuration with {} blocks", blocks instanceof Map<?, ?> map ? map.size() : 0);
	 return new ResponseEntity<>(obj, HttpStatus.OK);
	} catch (IOException | ParseException e) {
	 logger.error("Could not load coordinates.json", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @PostMapping("/updateCoordinates")
 public ResponseEntity<String> updateCoordinates(@RequestBody Map<String, Object> coordinatesData) {
	logger.info("Updating coordinate configuration");
	if (!isValidCoordinateConfiguration(coordinatesData)) {
	 logger.warn("Rejected invalid coordinate configuration");
	 return new ResponseEntity<>("Invalid coordinate configuration", HttpStatus.BAD_REQUEST);
	}
	try {
	 OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File("src/main/resources/templates/coordinates.json"), coordinatesData);
	 Helper.reloadCoordinates();
	 Map<?, ?> blocks = (Map<?, ?>) coordinatesData.get("coordinates");
	 logger.info("Coordinate configuration updated with {} blocks", blocks.size());
	 return new ResponseEntity<>("Success", HttpStatus.OK);
	} catch (IOException e) {
	 logger.error("Could not update coordinate configuration", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 private boolean isValidCoordinateConfiguration(Map<String, Object> configuration) {
	if (!(configuration.get("templates") instanceof Map<?, ?> templates) || templates.isEmpty()
					|| !(configuration.get("coordinates") instanceof Map<?, ?> blocks) || blocks.isEmpty()) {
	 return false;
	}
	for (Map.Entry<?, ?> entry : blocks.entrySet()) {
	 if (!(entry.getKey() instanceof String) || !(entry.getValue() instanceof Map<?, ?> block)
					 || !(block.get("label") instanceof String) || !(block.get("type") instanceof String type)
					 || !(block.get("templates") instanceof List<?>) || !(block.get("posX") instanceof Number)
					 || !(block.get("posY") instanceof Number) || !(block.get("sizeX") instanceof Number sizeX)
					 || !(block.get("sizeY") instanceof Number sizeY) || sizeX.intValue() <= 0 || sizeY.intValue() <= 0) {
		return false;
	 }
	 if ("text".equals(type) && (!(block.get("fontFamily") instanceof String)
					 || !(block.get("fontStyle") instanceof String) || !(block.get("fontSize") instanceof Number fontSize)
					 || fontSize.intValue() <= 0 || !(block.get("textColor") instanceof String))) {
		return false;
	 }
	 if ("image".equals(type) && block.get("opacity") instanceof Number opacity
					 && (opacity.doubleValue() < 0.0 || opacity.doubleValue() > 1.0)) {
		return false;
	 }
	}
	return true;
 }

	private static final Map<String, Path> BACKGROUND_TEMPLATES = Map.ofEntries(
		Map.entry("men", Paths.get("src/main/resources/pictures/template/men/matchdayTemp.png").toAbsolutePath().normalize()),
		Map.entry("men-matchday", Paths.get("src/main/resources/pictures/template/men/matchdayTemp.png").toAbsolutePath().normalize()),
		Map.entry("men-result", Paths.get("src/main/resources/pictures/template/men/resultTemp.png").toAbsolutePath().normalize()),
		Map.entry("men-halftime", Paths.get("src/main/resources/pictures/template/men/halftimeTemp.png").toAbsolutePath().normalize()),
		Map.entry("men-finish", Paths.get("src/main/resources/pictures/template/men/finishTemp.png").toAbsolutePath().normalize()),
		Map.entry("men-lineup", Paths.get("src/main/resources/pictures/template/men/teamTemp.png").toAbsolutePath().normalize()),
		Map.entry("youth", Paths.get("src/main/resources/pictures/template/youth/matchdayTemp.png").toAbsolutePath().normalize()),
		Map.entry("youth-matchday", Paths.get("src/main/resources/pictures/template/youth/matchdayTemp.png").toAbsolutePath().normalize()),
		Map.entry("youth-result", Paths.get("src/main/resources/pictures/template/youth/resultTemp.png").toAbsolutePath().normalize()),
		Map.entry("birthday", Paths.get("src/main/resources/pictures/template/men/birthday/birthday_all.png").toAbsolutePath().normalize()),
		Map.entry("men-birthday", Paths.get("src/main/resources/pictures/template/men/birthday/birthday_all.png").toAbsolutePath().normalize())
	);

 @GetMapping("/getBackgroundImage")
 public ResponseEntity<byte[]> getBackgroundImage(@RequestParam(value = "template", required = false) String template,
					@RequestParam(value = "type", required = false) String type) throws IOException {
	String selectedTemplate = template != null ? template : type;
	if (selectedTemplate == null) {
	 logger.warn("Background image request rejected because template/type is missing");
	 return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
	}
	Path filePath = BACKGROUND_TEMPLATES.get(selectedTemplate);
	if (filePath == null) {
	 logger.warn("Unknown background template requested: '{}'", selectedTemplate);
	 return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
	}
	if (Files.exists(filePath)) {
	 return new ResponseEntity<>(Files.readAllBytes(filePath), HttpStatus.OK);
	}
	return new ResponseEntity<>(HttpStatus.NOT_FOUND);
 }

 @GetMapping("/getPlayerImages")
 public ResponseEntity<List<String>> getPlayerImages() {
	List<String> images = getPlayerImageService().getAvailableImageNames();
	return new ResponseEntity<>(images, HttpStatus.OK);
 }

 @GetMapping("/getBirthdayPlayers")
 public ResponseEntity<List<Map<String, Object>>> getBirthdayPlayers() {
	try {
	 JSONObject root = (JSONObject) readJsonFile("players.json");
	 if (root == null || !(root.get("players") instanceof JSONArray players)) {
		return new ResponseEntity<>(Collections.emptyList(), HttpStatus.OK);
	 }
	 ZoneId berlin = ZoneId.of("Europe/Berlin");
	 LocalDate today = LocalDate.now(berlin);
	 List<Map<String, Object>> result = new ArrayList<>();
	 for (Object o : players) {
		if (o instanceof JSONObject p) {
		 PlayerModel player = parsePlayerModel(p);
		 Map<String, Object> map = new HashMap<>();
		 map.put("id", player.getId());
		 map.put("number", player.getNumber());
		 map.put("name", player.getName());
		 map.put("nickname", player.getNickname());
		 map.put("displayName", player.getDisplayNameForBirthday());
		 map.put("firstName", player.getFirstName());
		 map.put("lastName", player.getLastName());
		 map.put("birthday", player.getBirthday());
		 map.put("firstTeam", player.isFirstTeam());
		 map.put("secondTeam", player.isSecondTeam());
		 map.put("imageFile", player.getImageFile());
		 map.put("resolvedImageFile", getPlayerImageService().resolveImageFileName(player));
		 boolean isToday = player.isBirthdayOn(today);
		 map.put("isBirthdayToday", isToday);
		 map.put("age", player.getAge(today));
		 map.put("daysUntilBirthday", calculateDaysUntilBirthday(player.getBirthday(), today));
		 result.add(map);
		}
	 }
	 result.sort((a, b) -> {
		int d1 = (Integer) a.get("daysUntilBirthday");
		int d2 = (Integer) b.get("daysUntilBirthday");
		if (d1 != d2) return Integer.compare(d1, d2);
		int n1 = (Integer) a.get("number");
		int n2 = (Integer) b.get("number");
		return Integer.compare(n1, n2);
	 });
	 return new ResponseEntity<>(result, HttpStatus.OK);
	} catch (IOException | ParseException | RuntimeException e) {
	 logger.error("Could not load birthday players", e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @GetMapping(value = "/getBirthdayPreview", produces = MediaType.IMAGE_PNG_VALUE)
 public ResponseEntity<byte[]> getBirthdayPreview(@RequestParam("playerId") int playerId,
												  @RequestParam(value = "firstName", required = false) String firstNameOverride,
												  @RequestParam(value = "imageFile", required = false) String imageFileOverride) {
	try {
	 PlayerModel player = findPlayerById(playerId);
	 if (player == null) {
		logger.warn("Player with id {} not found for birthday preview", playerId);
		return new ResponseEntity<>(HttpStatus.NOT_FOUND);
	 }
	 if (firstNameOverride != null && !firstNameOverride.isBlank()) {
		player.setNickname(firstNameOverride.trim());
	 }
	 if (imageFileOverride != null && !imageFileOverride.isBlank()) {
		player.setImageFile(imageFileOverride.trim());
	 }
	 BufferedImage image = getBirthdayCreator().createBirthdayImage(player);
	 ByteArrayOutputStream baos = new ByteArrayOutputStream();
	 ImageIO.write(Helper.scaleToPreview(image), "png", baos);
	 return new ResponseEntity<>(baos.toByteArray(), HttpStatus.OK);
	} catch (IOException | ParseException | RuntimeException e) {
	 logger.error("Could not generate birthday preview for player {}", playerId, e);
	 return new ResponseEntity<>(HttpStatus.BAD_GATEWAY);
	}
 }

 @PostMapping("/sendBirthdayTelegram")
 public ResponseEntity<Map<String, Object>> sendBirthdayTelegram(@RequestParam("playerId") int playerId,
																 @RequestParam(value = "firstName", required = false) String firstNameOverride,
																 @RequestParam(value = "imageFile", required = false) String imageFileOverride) {
	try {
	 PlayerModel player = findPlayerById(playerId);
	 if (player == null) {
		return new ResponseEntity<>(Map.of("success", false, "message", "Spieler nicht gefunden"), HttpStatus.NOT_FOUND);
	 }
	 if (firstNameOverride != null && !firstNameOverride.isBlank()) {
		player.setNickname(firstNameOverride.trim());
	 }
	 if (imageFileOverride != null && !imageFileOverride.isBlank()) {
		player.setImageFile(imageFileOverride.trim());
	 }
	 BufferedImage image = getBirthdayCreator().createBirthdayImage(player);
	 File savedFile = getBirthdayCreator().saveBirthdayImage(player, image);

	 LocalDate today = LocalDate.now(ZoneId.of("Europe/Berlin"));
	 int age = player.getAge(today);
	 String caption = formatBirthdayCaption(player, age);

	 if (telegramBot == null) {
		logger.warn("Telegram bot is not available to send birthday image");
		return new ResponseEntity<>(Map.of("success", false, "message", "TelegramBot ist nicht aktiv"), HttpStatus.SERVICE_UNAVAILABLE);
	 }
	 boolean sent = telegramBot.sendBirthdayPhoto(savedFile, caption);
	 if (sent) {
		logger.info("Sent birthday image for player '{}' to Telegram", player.getName());
		return new ResponseEntity<>(Map.of("success", true, "message", "Geburtstagsbild erfolgreich an Telegram gesendet!"), HttpStatus.OK);
	 } else {
		return new ResponseEntity<>(Map.of("success", false, "message", "Fehler beim Senden an Telegram"), HttpStatus.INTERNAL_SERVER_ERROR);
	 }
	} catch (IOException | ParseException | RuntimeException e) {
	 logger.error("Could not send birthday image to Telegram for player {}", playerId, e);
	 return new ResponseEntity<>(Map.of("success", false, "message", "Fehler: " + e.getMessage()), HttpStatus.BAD_GATEWAY);
	}
 }

 private void sendAutomaticBirthdayWishes() {
	try {
	 JSONObject root = (JSONObject) readJsonFile("players.json");
	 if (root == null || !(root.get("players") instanceof JSONArray players)) {
		return;
	 }
	 ZoneId berlin = ZoneId.of("Europe/Berlin");
	 LocalDate today = LocalDate.now(berlin);
	 for (Object o : players) {
		if (o instanceof JSONObject p) {
		 PlayerModel player = parsePlayerModel(p);
		 if (player.isBirthdayOn(today)) {
			logger.info("Today is birthday of player: {} ({})", player.getName(), player.getBirthday());
			BufferedImage image = getBirthdayCreator().createBirthdayImage(player);
			File savedFile = getBirthdayCreator().saveBirthdayImage(player, image);
			int age = player.getAge(today);
			String caption = formatBirthdayCaption(player, age);
			if (telegramBot != null) {
			 telegramBot.sendAutomaticBirthdayPhoto(savedFile, caption);
			 logger.info("Sent automatic birthday photo to Telegram exclusively for main user for player {}", player.getName());
			}
		 }
		}
	 }
	} catch (IOException | ParseException | RuntimeException e) {
	 logger.error("Error checking/sending scheduled birthday wishes", e);
	}
 }

 private String formatBirthdayCaption(PlayerModel player, int age) {
	String recipient = player.getName();
	if (player.getNickname() != null && !player.getNickname().isBlank() && !player.getName().contains(player.getNickname())) {
		String firstName = player.getFirstName();
		String lastName = player.getLastName();
		if (!firstName.isBlank() && !lastName.isBlank()) {
			recipient = firstName + " '" + player.getNickname().trim() + "' " + lastName;
		} else {
			recipient = player.getName() + " (" + player.getNickname().trim() + ")";
		}
	}
	return age > 0
			? String.format("🎂 Der FSV wünscht %s alles Gute zum %d. Geburtstag! 🎉", recipient, age)
			: String.format("🎂 Der FSV wünscht %s alles Gute zum Geburtstag! 🎉", recipient);
 }

 private PlayerModel findPlayerById(int id) throws IOException, ParseException {
	JSONObject root = (JSONObject) readJsonFile("players.json");
	if (root == null || !(root.get("players") instanceof JSONArray players)) {
	 return null;
	}
	for (Object o : players) {
	 if (o instanceof JSONObject p && p.get("id") != null) {
		try {
		 if (Integer.parseInt(p.get("id").toString()) == id) {
			return parsePlayerModel(p);
		 }
		} catch (NumberFormatException ignored) {}
	 }
	}
	return null;
 }

 private PlayerModel parsePlayerModel(JSONObject p) {
	PlayerModel pm = new PlayerModel();
	if (p.get("id") != null) {
	 try {
		pm.setId(Integer.parseInt(p.get("id").toString()));
	 } catch (NumberFormatException ignored) {}
	}
	if (p.get("number") != null) {
	 try {
		pm.setNumber(Integer.parseInt(p.get("number").toString()));
	 } catch (NumberFormatException ignored) {}
	}
	pm.setName(p.get("name") != null ? p.get("name").toString() : "");
	Object nickObj = p.get("nickname") != null ? p.get("nickname") : p.get("spitzname");
	if (nickObj != null && !nickObj.toString().isBlank()) {
		pm.setNickname(nickObj.toString().trim());
	}
	pm.setBirthday(p.get("birthday") != null ? p.get("birthday").toString() : "");
	pm.setFirstTeam(p.get("firstTeam") == null || Boolean.parseBoolean(p.get("firstTeam").toString()));
	pm.setSecondTeam(p.get("secondTeam") != null && Boolean.parseBoolean(p.get("secondTeam").toString()));
	if (p.get("imageFile") != null) {
	 pm.setImageFile(p.get("imageFile").toString());
	}
	if (p.get("frontalImageFile") != null) {
	 pm.setFrontalImageFile(p.get("frontalImageFile").toString());
	}
	if (p.get("seitlichImageFile") != null) {
	 pm.setSeitlichImageFile(p.get("seitlichImageFile").toString());
	}
	if (p.get("frontalDriveId") != null) {
	 pm.setFrontalDriveId(p.get("frontalDriveId").toString());
	}
	if (p.get("seitlichDriveId") != null) {
	 pm.setSeitlichDriveId(p.get("seitlichDriveId").toString());
	}
	return pm;
 }

 private int calculateDaysUntilBirthday(String birthday, LocalDate today) {
	if (birthday == null || birthday.isBlank()) {
	 return 999;
	}
	try {
	 LocalDate bday = LocalDate.parse(birthday.trim());
	 LocalDate nextBday = bday.withYear(today.getYear());
	 if (nextBday.isBefore(today)) {
		nextBday = nextBday.plusYears(1);
	 }
	 return (int) java.time.temporal.ChronoUnit.DAYS.between(today, nextBday);
	} catch (DateTimeParseException e) {
	 return 999;
	}
 }

 private BirthdayCreator getBirthdayCreator() {
	if (this.birthdayCreator == null) {
	 this.birthdayCreator = new BirthdayCreator(getPlayerImageService());
	}
	return this.birthdayCreator;
 }

 private PlayerImageService getPlayerImageService() {
	if (this.playerImageService == null) {
	 this.playerImageService = new PlayerImageService();
	}
	return this.playerImageService;
 }

 private GoogleDriveService getGoogleDriveService() {
	if (this.googleDriveService == null) {
	 this.googleDriveService = new GoogleDriveService();
	}
	return this.googleDriveService;
 }
}
