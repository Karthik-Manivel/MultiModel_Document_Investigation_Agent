package com.documind.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.IntStream;

import com.documind.config.RetrievalProperties;
import com.documind.model.document.DocumentChunk;
import com.documind.model.document.PageContent;
import org.junit.jupiter.api.Test;

class DocumentChunkerTest {

	private static final int CHUNK_SIZE = 200;

	private static final int OVERLAP = 50;

	private final DocumentChunker chunker = new DocumentChunker(
			new RetrievalProperties(CHUNK_SIZE, OVERLAP, 5, 0.25, 1.2, 0.75));

	@Test
	void shortPagesBecomeOneChunkEachAndKeepTheirPageNumber() {
		List<DocumentChunk> chunks = chunker.chunk("doc-1", "report.pdf", List.of(new PageContent(1, "First page."),
				new PageContent(2, "   "), new PageContent(3, "Third page.")));

		assertThat(chunks).extracting(DocumentChunk::chunkId).containsExactly("doc-1-c0001", "doc-1-c0002");
		assertThat(chunks).extracting(DocumentChunk::pageNumber).containsExactly(1, 3);
		assertThat(chunks).extracting(DocumentChunk::sequence).containsExactly(1, 2);
		assertThat(chunks).extracting(DocumentChunk::content).containsExactly("First page.", "Third page.");
		assertThat(chunks).allSatisfy(c -> {
			assertThat(c.documentId()).isEqualTo("doc-1");
			assertThat(c.documentName()).isEqualTo("report.pdf");
		});
	}

	@Test
	void longTextIsSplitIntoBoundedOverlappingChunksWithinOnePage() {
		String text = String.join(" ",
				IntStream.rangeClosed(1, 120).mapToObj(i -> "Sentence number " + i + " ends here.").toList());

		List<DocumentChunk> chunks = chunker.chunk("doc-2", "notes.txt",
				List.of(new PageContent(null, text), new PageContent(null, "Tail page.")));

		assertThat(chunks).hasSizeGreaterThan(3);
		assertThat(chunks).allSatisfy(c -> assertThat(c.content().length()).isLessThanOrEqualTo(CHUNK_SIZE));
		assertThat(chunks).extracting(DocumentChunk::pageNumber).containsOnlyNulls();
		assertThat(chunks.getLast().content()).isEqualTo("Tail page.");
		List<DocumentChunk> firstPage = chunks.subList(0, chunks.size() - 1);
		for (int i = 1; i < firstPage.size(); i++) {
			String previous = firstPage.get(i - 1).content();
			String current = firstPage.get(i).content();
			assertThat(previous).as("chunk %d overlaps the previous chunk", i + 1).contains(current.substring(0, 10));
			assertThat(text.charAt(text.indexOf(current) - 1)).as("chunks start on a word boundary").isEqualTo(' ');
		}
		assertThat(firstPage.getFirst().content()).startsWith("Sentence number 1 ");
		assertThat(firstPage.getLast().content()).endsWith("Sentence number 120 ends here.");
		assertThat(String.join(" ", firstPage.stream().map(DocumentChunk::content).toList()))
			.contains("Sentence number 60 ends here.");
	}

	@Test
	void chunksPreferSentenceBoundaries() {
		String text = "A".repeat(150) + ". " + "B".repeat(150) + ".";

		List<String> pieces = chunker.split(text);

		assertThat(pieces.getFirst()).isEqualTo("A".repeat(150) + ".");
	}

}
