package com.documind.util;

import java.util.regex.Pattern;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Masks API keys in text that may reach logs, traces or API responses (for example provider error messages).
 */
@Component
public class SecretRedactor {

	private static final String MASK = "[REDACTED]";

	private static final Pattern KNOWN_KEY_FORMATS = Pattern
		.compile("AIza[0-9A-Za-z_\\-]{20,}|sk-[A-Za-z0-9_\\-]{16,}|(?i)(api[-_]?key|key|token|authorization)=[^&\\s\"']+");

	private final String configuredKey;

	public SecretRedactor(Environment environment) {
		this.configuredKey = environment.getProperty("LLM_API_KEY", "");
	}

	public String redact(String text) {
		if (text == null) {
			return null;
		}
		String result = text;
		if (configuredKey.length() >= 8) {
			result = result.replace(configuredKey, MASK);
		}
		return KNOWN_KEY_FORMATS.matcher(result).replaceAll(MASK);
	}

}
