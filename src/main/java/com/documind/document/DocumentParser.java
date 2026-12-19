package com.documind.document;

import com.documind.model.document.ExtractedDocument;

public interface DocumentParser {

	/** Detects the media type from content and file name (for example {@code application/pdf}). */
	String detectContentType(byte[] content, String filename);

	/**
	 * Extracts text. Page numbers are populated only when the format exposes reliable page boundaries;
	 * otherwise pages carry a {@code null} page number.
	 */
	ExtractedDocument parse(byte[] content, String filename);

}
