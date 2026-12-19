package com.documind.model.document;

import java.util.List;

public record ExtractedDocument(String detectedContentType, String text, List<PageContent> pages,
		boolean pageNumbersAvailable, boolean truncated) {

	public ExtractedDocument {
		text = text == null ? "" : text;
		pages = pages == null ? List.of() : List.copyOf(pages);
	}

	public boolean isBlank() {
		return text.isBlank();
	}

}
