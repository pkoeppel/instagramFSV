package org.fsv.instagramuploader.service;

import org.fsv.instagramuploader.model.PlayerModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Stream;

@Service
public class PlayerImageService {
	private static final Logger logger = LoggerFactory.getLogger(PlayerImageService.class);
	private static final Path PRIMARY_PLAYERS_DIR = Paths.get("src/main/resources/pictures/players");
	private static final Path FALLBACK_PLAYERS_DIR = Paths.get("pictures/players");

	public Path getPlayersDirectory() {
		if (Files.isDirectory(PRIMARY_PLAYERS_DIR)) {
			return PRIMARY_PLAYERS_DIR;
		}
		if (Files.isDirectory(FALLBACK_PLAYERS_DIR)) {
			return FALLBACK_PLAYERS_DIR;
		}
		return PRIMARY_PLAYERS_DIR;
	}

	public List<String> getAvailableImageNames() {
		Path dir = getPlayersDirectory();
		if (!Files.isDirectory(dir)) {
			return Collections.emptyList();
		}
		try (Stream<Path> stream = Files.list(dir)) {
			return stream.filter(Files::isRegularFile)
					.map(Path::getFileName)
					.filter(Objects::nonNull)
					.map(Path::toString)
					.filter(name -> name.matches("(?i).*\\.(png|jpg|jpeg)"))
					.sorted(String.CASE_INSENSITIVE_ORDER)
					.toList();
		} catch (IOException e) {
			logger.error("Could not list player image directory {}", dir, e);
			return Collections.emptyList();
		}
	}

	public String resolveImageFileName(PlayerModel player) {
		if (player == null) {
			return null;
		}
		List<String> available = getAvailableImageNames();
		if (available.isEmpty()) {
			return null;
		}

		if (player.getImageFile() != null && !player.getImageFile().isBlank()) {
			String configured = player.getImageFile().trim();
			for (String file : available) {
				if (file.equalsIgnoreCase(configured)) {
					return file;
				}
			}
		}

		String fullName = player.getName();
		if (fullName == null || fullName.isBlank()) {
			return null;
		}

		String[] parts = fullName.trim().split("\\s+");
		String firstName = parts[0];
		String lastName = parts.length > 1 ? parts[parts.length - 1] : "";

		String normLastFirst = normalize(lastName + firstName);
		String normFirstLast = normalize(firstName + lastName);
		String normLast = normalize(lastName);

		for (String file : available) {
			String base = getBaseName(file);
			String normBase = normalize(base);
			if (normBase.equals(normLastFirst)) {
				return file;
			}
		}

		for (String file : available) {
			String base = getBaseName(file);
			String normBase = normalize(base);
			if (normBase.equals(normFirstLast)) {
				return file;
			}
		}

		if (!normLast.isBlank() && normLast.length() >= 4) {
			for (String file : available) {
				String base = getBaseName(file);
				String normBase = normalize(base);
				if (normBase.startsWith(normLast) || normBase.endsWith(normLast)) {
					return file;
				}
			}
		}

		return null;
	}

	public BufferedImage loadPlayerImage(PlayerModel player) {
		String fileName = resolveImageFileName(player);
		if (fileName == null) {
			logger.warn("No image found for player '{}'", player != null ? player.getName() : null);
			return null;
		}
		Path filePath = getPlayersDirectory().resolve(fileName);
		if (!Files.exists(filePath)) {
			logger.warn("Player image file does not exist: {}", filePath);
			return null;
		}
		try {
			BufferedImage raw = ImageIO.read(filePath.toFile());
			if (raw == null) {
				logger.warn("Failed to decode player image: {}", filePath);
				return null;
			}
			return preparePlayerImage(raw, fileName);
		} catch (IOException e) {
			logger.error("Error reading player image {}", filePath, e);
			return null;
		}
	}

	public BufferedImage preparePlayerImage(BufferedImage source, String fileName) {
		boolean isPng = fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".png");
		int width = source.getWidth();
		int height = source.getHeight();
		BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);

		boolean hasTransparency = source.getColorModel().hasAlpha();

		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int argb = source.getRGB(x, y);
				int r = (argb >> 16) & 0xff;
				int g = (argb >> 8) & 0xff;
				int b = argb & 0xff;

				if (hasTransparency && isPng) {
					result.setRGB(x, y, argb);
				} else {
					if (r < 18 && g < 18 && b < 18) {
						result.setRGB(x, y, 0);
					} else if (r < 30 && g < 30 && b < 30) {
						int maxVal = Math.max(r, Math.max(g, b));
						int alpha = (int) (((maxVal - 18) / 12.0) * 255.0);
						alpha = Math.max(0, Math.min(255, alpha));
						result.setRGB(x, y, (alpha << 24) | (r << 16) | (g << 8) | b);
					} else {
						result.setRGB(x, y, (255 << 24) | (r << 16) | (g << 8) | b);
					}
				}
			}
		}
		return result;
	}

	private static String getBaseName(String fileName) {
		int dot = fileName.lastIndexOf('.');
		return dot != -1 ? fileName.substring(0, dot) : fileName;
	}

	private static String normalize(String s) {
		if (s == null) {
			return "";
		}
		return s.replace("ä", "ae")
				.replace("ö", "oe")
				.replace("ü", "ue")
				.replace("ß", "ss")
				.replace("Ä", "Ae")
				.replace("Ö", "Oe")
				.replace("Ü", "Ue")
				.replace("é", "e")
				.replace("è", "e")
				.replaceAll("[^a-zA-Z0-9]", "")
				.toLowerCase(Locale.ROOT);
	}
}
