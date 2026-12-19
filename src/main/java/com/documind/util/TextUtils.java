package com.documind.util;

public final class TextUtils {

	private TextUtils() {
	}

	public static String truncate(String text, int maxChars) {
		if (text == null) {
			return "";
		}
		return text.length() <= maxChars ? text : text.substring(0, Math.max(0, maxChars - 3)).stripTrailing() + "...";
	}

	public static String singleLine(String text) {
		return text == null ? "" : text.replaceAll("\\s+", " ").strip();
	}

	public static boolean isBlank(String text) {
		return text == null || text.isBlank();
	}

	public static double round(double value, int decimals) {
		double factor = Math.pow(10, decimals);
		return Math.round(value * factor) / factor;
	}

}
