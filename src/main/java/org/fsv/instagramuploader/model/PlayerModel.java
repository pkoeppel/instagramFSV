package org.fsv.instagramuploader.model;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeParseException;

@Getter
@Setter
public class PlayerModel {
	private Integer id;
	private int number;
	private String name;
	private String nickname;
	private String birthday;
	private boolean firstTeam = true;
	private boolean secondTeam;
	private String role;
	private boolean goalkeeper;
	private boolean captain;
	private String imageFile;
	private String frontalImageFile;
	private String seitlichImageFile;
	private String frontalDriveId;
	private String seitlichDriveId;

	public PlayerModel() {
	}

	public String getImageFile() {
		if (imageFile != null && !imageFile.isBlank()) {
			return imageFile;
		}
		return seitlichImageFile;
	}

	public String getSeitlichImageFile() {
		if (seitlichImageFile != null && !seitlichImageFile.isBlank()) {
			return seitlichImageFile;
		}
		return imageFile;
	}

	public String getFirstName() {
		if (name == null || name.isBlank()) {
			return "";
		}
		String[] parts = name.trim().split("\\s+");
		return parts[0];
	}

	public String getLastName() {
		if (name == null || name.isBlank()) {
			return "";
		}
		String[] parts = name.trim().split("\\s+");
		return parts.length > 1 ? parts[parts.length - 1] : "";
	}

	public String getDisplayNameForBirthday() {
		if (nickname != null && !nickname.isBlank()) {
			return nickname.trim();
		}
		return getFirstName();
	}

	public String getSpitzname() {
		return nickname;
	}

	public void setSpitzname(String spitzname) {
		this.nickname = spitzname;
	}

	public int getAge(LocalDate onDate) {
		if (birthday == null || birthday.isBlank()) {
			return 0;
		}
		try {
			LocalDate bday = LocalDate.parse(birthday.trim());
			return Period.between(bday, onDate).getYears();
		} catch (DateTimeParseException e) {
			return 0;
		}
	}

	public boolean isBirthdayOn(LocalDate date) {
		if (birthday == null || birthday.isBlank()) {
			return false;
		}
		try {
			LocalDate bday = LocalDate.parse(birthday.trim());
			return bday.getMonthValue() == date.getMonthValue() && bday.getDayOfMonth() == date.getDayOfMonth();
		} catch (DateTimeParseException e) {
			return false;
		}
	}
}

