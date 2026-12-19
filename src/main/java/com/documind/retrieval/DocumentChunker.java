package com.documind.retrieval;

import com.documind.config.RetrievalProperties;
import com.documind.model.document.DocumentChunk;
import com.documind.model.document.PageContent;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Splits page text into overlapping chunks. Chunks never span pages, so every chunk keeps the page number of its
 * source page (or {@code null} when the page is unknown).
 */
@Component
public class DocumentChunker {

	private final int chunkSize;

	private final int overlap;

	public DocumentChunker(RetrievalProperties properties) {
		this.chunkSize = properties.chunkSize();
		this.overlap = properties.chunkOverlap();
	}

	public List<DocumentChunk> chunk(String documentId, String documentName, List<PageContent> pages) {
		List<DocumentChunk> chunks = new ArrayList<>();
		int sequence = 0;
		for (PageContent page : pages) {
			if (page.text() == null || page.text().isBlank()) {
				continue;
			}
			for (String piece : split(page.text())) {
				sequence++;
				chunks.add(new DocumentChunk("%s-c%04d".formatted(documentId, sequence), documentId, documentName,
						page.pageNumber(), sequence, piece));
			}
		}
		return chunks;
	}

	List<String> split(String text) {
		List<String> pieces = new ArrayList<>();
		int length = text.length();
		int start = 0;
		while (start < length) {
			int end = Math.min(start + chunkSize, length);
			if (end < length) {
				int boundary = findBreak(text, start + chunkSize / 2, end);
				if (boundary > start) {
					end = boundary;
				}
			}
			String piece = text.substring(start, end).strip();
			if (!piece.isEmpty()) {
				pieces.add(piece);
			}
			if (end >= length) {
				break;
			}
			int next = end - overlap;
			if (next <= start) {
				next = end;
			}
			while (next < end && !Character.isWhitespace(text.charAt(next - 1))) {
				next++;
			}
			start = next;
		}
		return pieces;
	}

	/** Prefers a paragraph break, then a sentence end, then any whitespace; returns an exclusive end index. */
	private static int findBreak(String text, int from, int to) {
		int paragraph = text.lastIndexOf("\n\n", to - 1);
		if (paragraph >= from) {
			return paragraph;
		}
		for (int i = to - 1; i > from; i--) {
			char c = text.charAt(i - 1);
			if ((c == '.' || c == '!' || c == '?') && Character.isWhitespace(text.charAt(i))) {
				return i;
			}
		}
		for (int i = to - 1; i > from; i--) {
			if (Character.isWhitespace(text.charAt(i))) {
				return i;
			}
		}
		return -1;
	}

}
