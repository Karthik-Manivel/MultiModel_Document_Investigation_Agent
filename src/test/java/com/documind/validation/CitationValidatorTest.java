package com.documind.validation;

import static com.documind.TestFixtures.evidence;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.documind.model.document.DocumentChunk;
import com.documind.model.document.DocumentIngestionStatus;
import com.documind.model.document.DocumentMetadata;
import com.documind.model.document.ExtractedDocument;
import com.documind.model.document.StoredDocument;
import com.documind.model.evidence.EvidenceItem;
import com.documind.model.evidence.RetrievalMetadata;
import com.documind.model.report.SourceCitation;
import com.documind.repository.DocumentRepository;
import org.junit.jupiter.api.Test;

class CitationValidatorTest {

	private final DocumentRepository repository = new DocumentRepository();

	private final CitationValidator validator = new CitationValidator(repository);

	@Test
	void groupedCitationsAreNormalizedToSeparateBrackets() {
		CitationValidator.SanitizedText result = validator.sanitize("Costs rose [E1, e3] and risk grew [ E2 ; E3 ].",
				Set.of("E1", "E2", "E3"));

		assertThat(result.text()).isEqualTo("Costs rose [E1][E3] and risk grew [E2][E3].");
		assertThat(result.citedIds()).containsExactly("E1", "E3", "E2");
		assertThat(result.removedIds()).isEmpty();
	}

	@Test
	void unknownCitationsAreRemovedWithoutLeavingDanglingSpaces() {
		CitationValidator.SanitizedText result = validator.sanitize("Costs rose [E1, E9]. Invented [E7]. Done [E2]",
				Set.of("E1", "E2"));

		assertThat(result.text()).isEqualTo("Costs rose [E1]. Invented. Done [E2]");
		assertThat(result.citedIds()).containsExactly("E1", "E2");
		assertThat(result.removedIds()).containsExactly("E9", "E7");
	}

	@Test
	void nullTextIsSanitizedToEmpty() {
		assertThat(validator.sanitize(null, Set.of("E1")).text()).isEmpty();
	}

	@Test
	void citationsAreVerifiedAgainstStoredChunks() {
		storeChunk(new DocumentChunk("doc-a-cE1", "doc-a", "doc-a.txt", 3, 1, "Exact stored passage."));
		storeChunk(new DocumentChunk("doc-a-cE2", "doc-a", "doc-a.txt", 3, 2, "Another stored passage."));
		EvidenceItem verified = evidence("E1", "SQ1", "doc-a", 3, "Exact stored passage.");
		EvidenceItem alteredPassage = evidence("E2", "SQ1", "doc-a", 3, "A passage the LLM rewrote.");
		EvidenceItem unknownChunk = evidence("E3", "SQ1", "doc-a", 3, "Exact stored passage.");
		EvidenceItem noMetadata = new EvidenceItem("E4", "doc-a", "doc-a.txt", 3, "Exact stored passage.", "SQ1",
				List.of("SQ1"), 0.5, null);
		EvidenceItem wrongPage = new EvidenceItem("E5", "doc-a", "doc-a.txt", 4, "Exact stored passage.", "SQ1",
				List.of("SQ1"), 0.5, new RetrievalMetadata("local-bm25", "doc-a-cE1", 1, 1, 1.0, List.of(), "q"));

		Map<String, SourceCitation> citations = validator
			.buildCitations(List.of(verified, alteredPassage, unknownChunk, noMetadata, wrongPage));

		assertThat(citations).containsOnlyKeys("E1", "E2", "E3", "E4", "E5");
		assertThat(citations.get("E1").verified()).isTrue();
		assertThat(citations.get("E1").pageLabel()).isEqualTo("Page 3");
		assertThat(citations.get("E1").chunkId()).isEqualTo("doc-a-cE1");
		assertThat(citations.values()).filteredOn(c -> !c.evidenceId().equals("E1"))
			.allSatisfy(c -> assertThat(c.verified()).as(c.evidenceId()).isFalse());
		assertThat(CitationValidator.pageLabel(null)).isEqualTo("Page unavailable");
	}

	private void storeChunk(DocumentChunk chunk) {
		DocumentMetadata metadata = new DocumentMetadata(chunk.documentId(), chunk.documentName(), "text/plain", 10,
				Instant.now(), DocumentIngestionStatus.INDEXED, true, 3, 10, 1, false);
		List<DocumentChunk> chunks = new java.util.ArrayList<>(repository.findById(chunk.documentId())
			.map(StoredDocument::chunks)
			.orElse(List.of()));
		chunks.add(chunk);
		repository.save(new StoredDocument(metadata, new ExtractedDocument("text/plain", "x", List.of(), true, false),
				chunks, null));
	}

}
