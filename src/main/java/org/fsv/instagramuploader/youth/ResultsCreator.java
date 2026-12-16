package org.fsv.instagramuploader.youth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.fsv.instagramuploader.ClubSelector;
import org.fsv.instagramuploader.FontClass;
import org.fsv.instagramuploader.Helper;
import org.fsv.instagramuploader.men.ResultCreator;
import org.fsv.instagramuploader.model.ClubModel;
import org.fsv.instagramuploader.model.ResultModel;
import org.json.simple.JSONObject;
import org.json.simple.parser.ParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

public class ResultsCreator {
 private static final Logger logger = LoggerFactory.getLogger(ResultsCreator.class);
 private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
 private final ResultCreator menResultCreator = new ResultCreator();
 
 @SuppressFBWarnings(value = "SIC_INNER_SHOULD_BE_STATIC_ANON", justification = "Anonymous TypeReference is standard Jackson pattern")
 public Map<String, Integer> createResults(ArrayList<ResultModel> rmArr) throws IOException, ParseException {
	logger.info("Creating youth result images for {} games", rmArr.size());
	BufferedImage background = ImageIO.read(new File("src/main/resources/pictures/template/youth/resultTemp.png"));
	List<LocalDate> matchDates = new ArrayList<>();
	Map<String, Map<String, String>> teamInfo = OBJECT_MAPPER.readValue(new File("src/main/resources/templates/teamInfo.json"), new TypeReference<>() {
	});
	int blockStart = 530;
	int pageCount = 1;
	for (ResultModel rm : rmArr) {
	 if (blockStart > 1200) {
		blockStart = 530;
		String savePathPart = Helper.createMatchdaysHead(background, matchDates);
		Helper.savePicture(background, "src/main/resources/save/youth/" + savePathPart, "Result" + pageCount);
		background = ImageIO.read(new File("src/main/resources/pictures/template/youth/resultTemp.png"));
		pageCount++;
	 }
	 
	 Graphics g = background.getGraphics();
	 g.setColor(Color.GRAY);
	 int[] polyX = {0, 250, 225, 0};
	 int[] polyY = {blockStart, blockStart, blockStart + 100, blockStart + 100};
	 g.fillPolygon(polyX, polyY, polyY.length);
	 g.dispose();
	 Helper.writeOnPicture(background, rm.getValue("team") + "-Jugend", "team-name", FontClass.teamYouth, Color.BLACK, blockStart);
	 
	 Helper.writeOnPicture(background, rm.getValue("matchType"), "match-type-short", FontClass.simpleYouth, Color.BLACK, blockStart);
	 
	 checkMatchDate(matchDates, rm.getValue("date"));
	 
	 Map<String, String> teamConfig = teamInfo.getOrDefault(rm.getValue("team"), Map.of());
	 ClubModel homeClub = ClubSelector.searchYouthClub(gameClub(rm, "homeTeam"), teamConfig);
	 ClubModel awayClub = ClubSelector.searchYouthClub(gameClub(rm, "awayTeam"), teamConfig);
	 if (homeClub != null && awayClub != null) {
		if ("Abgesagt".equals(rm.text())) {
		 logger.debug("Rendering cancelled youth game: team={}, date={}", rm.getValue("team"), rm.getValue("date"));
		 Helper.pictureOnPicture(background, ImageIO.read(new File(homeClub.getClubLogoDir())), "logo-left-result", blockStart);
		 Helper.pictureOnPicture(background, ImageIO.read(new File(awayClub.getClubLogoDir())), "logo-right-result", blockStart);
		 Helper.writeOnPicture(background, "Abgesagt!", "center-point-stats", FontClass.clubOwnYouth, Color.BLACK, blockStart);
		} else {
		 String matchType = rm.getValue("matchType");
		 String matchTypeLower = matchType != null ? matchType.toLowerCase(Locale.ROOT) : "";
		 
		 if (matchTypeLower.contains("kinder")) {
			logger.debug("Rendering youth festival result: team={}, date={}", rm.getValue("team"), rm.getValue("date"));
			Helper.pictureOnPicture(background, ImageIO.read(new File(Objects.requireNonNull(ClubSelector.searchOwnYouthClub(teamConfig)).getClubLogoDir())), "logo-left-result", blockStart);
			Helper.writeOnPicture(background, "Kinderfest!", "center-point-stats", FontClass.clubOwnYouth, Color.BLACK, blockStart);
		 } else {
			String gameResult = loadResult(rm);
			logger.debug("Rendering youth game result: team={}, date={}, result={}", rm.getValue("team"), rm.getValue("date"), gameResult);
			String homeTeamText = Helper.wrapString(homeClub.getClubName(), 23);
			String awayTeamText = Helper.wrapString(awayClub.getClubName(), 23);
			
			
			if (matchTypeLower.contains("liga") || matchTypeLower.contains("klasse")) {
			 homeTeamText += "\n" + clubStats(rm, "homeTeam");
			 awayTeamText += "\n" + clubStats(rm, "awayTeam");
			}
			Helper.writeOnPicture(background, homeTeamText, "club-name-stats-home", FontClass.simpleYouth, Color.BLACK, blockStart);
			Helper.writeOnPicture(background, awayTeamText, "club-name-stats-away", FontClass.simpleYouth, Color.BLACK, blockStart);
			Helper.pictureOnPicture(background, ImageIO.read(new File(homeClub.getClubLogoDir())), "logo-left-result", blockStart);
			Helper.pictureOnPicture(background, ImageIO.read(new File(awayClub.getClubLogoDir())), "logo-right-result", blockStart);
			Helper.writeOnPicture(background, gameResult, "center-point-stats", FontClass.resultYouth, Color.BLACK, blockStart);
		 }
		}
		blockStart += 210;
		Helper.deleteTempTxt(rm.id(), "youth-games");
	 } else {
		logger.warn("Cannot render youth result because one or both clubs could not be resolved: home={}, away={}", rm.getClubName("homeTeam"), rm.getClubName("awayTeam"));
	 }
	}
	String savePathPart = Helper.createMatchdaysHead(background, matchDates);
	Helper.savePicture(background, "src/main/resources/save/youth/" + savePathPart, "Result" + pageCount);
	
	Map<String, Integer> result = new HashMap<>();
	result.put(savePathPart, pageCount);
	logger.info("Youth result images created: path='{}', pages={}, renderedGames={}", savePathPart, pageCount, rmArr.size());
	return result;
 }
 
 private String loadResult(ResultModel rm) throws IOException {
	JSONObject match = new JSONObject();
	match.put("homeClub", new JSONObject((Map<?, ?>) rm.id().get("homeTeam")));
	match.put("awayClub", new JSONObject((Map<?, ?>) rm.id().get("awayTeam")));
	match.put("gameUrl", rm.getValue("gameUrl"));
	return (String) menResultCreator.getMatchDetails(match).get("result");
 }

 private ClubModel gameClub(ResultModel rm, String side) {
	return new ClubModel(rm.id().get(side) instanceof Map<?, ?> club ? club : null);
 }

 private String clubStats(ResultModel rm, String side) {
	if (rm.id().get(side) instanceof Map<?, ?> club && club.get("clubStats") != null) {
	 return club.get("clubStats").toString().strip();
	}
	return "";
 }

 private void checkMatchDate(List<LocalDate> matchDates, String date) {
	DateTimeFormatter dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd");
	LocalDate formattedDate = LocalDate.parse(date, dtf);
	if (!matchDates.contains(formattedDate)) {
	 matchDates.add(formattedDate);
	 Collections.sort(matchDates);
	}
 }
}
