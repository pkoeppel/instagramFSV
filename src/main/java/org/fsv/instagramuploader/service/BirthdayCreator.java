package org.fsv.instagramuploader.service;

import org.fsv.instagramuploader.FontRegistry;
import org.fsv.instagramuploader.Helper;
import org.fsv.instagramuploader.model.PlayerModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;

@Service
public class BirthdayCreator {
	private static final Logger logger = LoggerFactory.getLogger(BirthdayCreator.class);
	public static final int CANVAS_WIDTH = 768;
	public static final int CANVAS_HEIGHT = 1376;
	private static final String BACKGROUND_PATH = "src/main/resources/pictures/template/men/birthday/birthday_all.png";
	private static final String OVERLAY_PATH = "src/main/resources/pictures/template/men/birthday/birthday_overlay.png";
	private static final String SAVE_DIRECTORY = "src/main/resources/save/birthdays";

	private final PlayerImageService playerImageService;

	@Autowired
	public BirthdayCreator(PlayerImageService playerImageService) {
		this.playerImageService = playerImageService;
	}

	public BufferedImage createBirthdayImage(PlayerModel player) throws IOException {
		logger.info("Generating birthday image for player '{}' (#{}) [display: '{}']", player.getName(), player.getNumber(), player.getDisplayNameForBirthday());

		File bgFile = new File(BACKGROUND_PATH);
		if (!bgFile.exists()) {
			throw new IOException("Birthday background template not found at " + BACKGROUND_PATH);
		}
		File overlayFile = new File(OVERLAY_PATH);
		if (!overlayFile.exists()) {
			throw new IOException("Birthday overlay template not found at " + OVERLAY_PATH);
		}

		BufferedImage bgImage = ImageIO.read(bgFile);
		BufferedImage overlayImage = ImageIO.read(overlayFile);

		BufferedImage canvas = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = canvas.createGraphics();

		try {
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

			// 1. Base: Birthday all als Hintergrund
			g.drawImage(bgImage, 0, 0, CANVAS_WIDTH, CANVAS_HEIGHT, null);

			// 2. Spielerbild darauf (rechtes Fenster)
			drawPlayerImage(g, player);

			// 3. Overlay darauf
			g.drawImage(overlayImage, 0, 0, CANVAS_WIDTH, CANVAS_HEIGHT, null);

			// 4. Name darauf (mittlerer Block / Vorname)
			drawPlayerName(g, player);

		} finally {
			g.dispose();
		}

		return canvas;
	}

	public File saveBirthdayImage(PlayerModel player, BufferedImage image) throws IOException {
		Path dir = Paths.get(SAVE_DIRECTORY);
		if (!Files.exists(dir)) {
			Files.createDirectories(dir);
		}
		String cleanName = player.getName() != null ? player.getName().replaceAll("\\W+", "_") : "Unknown";
		String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
		String fileName = String.format("Birthday_%s_%s.jpg", cleanName, dateStr);
		File targetFile = dir.resolve(fileName).toFile();
		ImageIO.write(image, "jpeg", targetFile);
		logger.info("Saved birthday image to {}", targetFile.getAbsolutePath());
		return targetFile;
	}

	private void drawPlayerImage(Graphics2D g, PlayerModel player) {
		BufferedImage playerImg = playerImageService.loadPlayerImage(player);
		if (playerImg == null) {
			logger.warn("Could not load image for player '{}', skipping player image layer", player.getName());
			return;
		}

		Map<String, Object> block = Helper.getCoordinateBlock("birthday-player-image");
		int posX = 340;
		int posY = 330;
		int sizeX = 420;
		int sizeY = 740;
		float opacity = 1.0f;

		if (block != null) {
			if (block.get("posX") instanceof Number n) posX = n.intValue();
			if (block.get("posY") instanceof Number n) posY = n.intValue();
			if (block.get("sizeX") instanceof Number n) sizeX = n.intValue();
			if (block.get("sizeY") instanceof Number n) sizeY = n.intValue();
			if (block.get("opacity") instanceof Number n) opacity = Math.max(0.0f, Math.min(1.0f, n.floatValue()));
		}

		Composite origComposite = g.getComposite();
		if (opacity < 1.0f) {
			g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, opacity));
		}
		g.drawImage(playerImg, posX, posY, sizeX, sizeY, null);
		if (opacity < 1.0f) {
			g.setComposite(origComposite);
		}
	}

	private void drawPlayerName(Graphics2D g, PlayerModel player) {
		String displayName = player.getDisplayNameForBirthday();
		if (displayName == null || displayName.isBlank()) {
			return;
		}

		Map<String, Object> block = Helper.getCoordinateBlock("birthday-player-name");
		int posX = 55;
		int posY = 655;
		int sizeX = 395;
		int sizeY = 80;
		String fontFamily = "Calibri";
		String fontStyle = "bold";
		int fontSize = 44;
		Color color = Color.WHITE;
		String alignment = "center";
		String verticalAlignment = "middle";

		if (block != null) {
			if (block.get("posX") instanceof Number n) posX = n.intValue();
			if (block.get("posY") instanceof Number n) posY = n.intValue();
			if (block.get("sizeX") instanceof Number n) sizeX = n.intValue();
			if (block.get("sizeY") instanceof Number n) sizeY = n.intValue();
			if (block.get("fontFamily") instanceof String s && !s.isBlank()) fontFamily = s;
			if (block.get("fontStyle") instanceof String s && !s.isBlank()) fontStyle = s;
			if (block.get("fontSize") instanceof Number n) fontSize = n.intValue();
			if (block.get("alignment") instanceof String s) alignment = s;
			if (block.get("verticalAlignment") instanceof String s) verticalAlignment = s;
			if (block.get("textColor") instanceof String hex) {
				try {
					color = Color.decode(hex);
				} catch (NumberFormatException ignored) {
					logger.warn("Invalid text color for birthday-player-name: {}", hex);
				}
			}
		}

		int style = switch (fontStyle) {
			case "bold" -> Font.BOLD;
			case "italic" -> Font.ITALIC;
			case "bold-italic" -> Font.BOLD | Font.ITALIC;
			default -> Font.PLAIN;
		};

		Font font = FontRegistry.createFont(fontFamily, style, fontSize, new Font(Font.SANS_SERIF, style, fontSize));
		g.setFont(font);
		g.setColor(color);

		FontMetrics fm = g.getFontMetrics();
		int textWidth = fm.stringWidth(displayName);

		int x = switch (alignment) {
			case "left" -> posX;
			case "right" -> posX + sizeX - textWidth;
			default -> posX + (sizeX - textWidth) / 2;
		};

		int y = switch (verticalAlignment) {
			case "top" -> posY + fm.getAscent();
			case "bottom" -> posY + sizeY - fm.getDescent();
			default -> posY + (sizeY - fm.getHeight()) / 2 + fm.getAscent();
		};

		g.drawString(displayName, x, y);
	}
}
