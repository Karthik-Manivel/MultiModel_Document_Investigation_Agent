package com.documind.document;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

public enum SupportedDocumentFormat {

	PDF(".pdf", "application/pdf", Set.of("application/pdf")),
	DOCX(".docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
			Set.of("application/vnd.openxmlformats-officedocument.wordprocessingml.document",
					"application/x-tika-ooxml", "application/zip")),
	TXT(".txt", "text/plain", Set.of());

	private final String extension;

	private final String contentType;

	private final Set<String> acceptedDetectedTypes;

	SupportedDocumentFormat(String extension, String contentType, Set<String> acceptedDetectedTypes) {
		this.extension = extension;
		this.contentType = contentType;
		this.acceptedDetectedTypes = acceptedDetectedTypes;
	}

	public static Optional<SupportedDocumentFormat> fromFilename(String filename) {
		String lower = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
		return Arrays.stream(values()).filter(f -> lower.endsWith(f.extension)).findFirst();
	}

	/** Guards against renamed files, e.g. a binary uploaded as {@code .txt}. */
	public boolean acceptsDetectedType(String detectedType) {
		if (detectedType == null) {
			return false;
		}
		String type = detectedType.split(";")[0].strip().toLowerCase(Locale.ROOT);
		return this == TXT ? type.startsWith("text/") : acceptedDetectedTypes.contains(type);
	}

	public String contentType() {
		return contentType;
	}

	public static String supportedExtensions() {
		return Arrays.stream(values()).map(f -> f.extension).reduce((a, b) -> a + ", " + b).orElse("");
	}

}
