package com.documind.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.Set;

import com.documind.config.RetrievalProperties;
import com.documind.model.document.DocumentChunk;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LocalDocumentRetrieverTest {

	private LocalDocumentRetriever retriever;

	@BeforeEach
	void setUp() {
		retriever = new LocalDocumentRetriever(new RetrievalProperties(1000, 150, 5, 0.25, 1.2, 0.75));
		retriever.index("doc-a", List.of(chunk("doc-a", 1, "Database consistency is the main budget concern."),
				chunk("doc-a", 2, "Budget planning is owned by finance.")));
		retriever.index("doc-b", List.of(chunk("doc-b", 1, "The cafeteria opens after the move."),
				chunk("doc-b", 2, "Parking permits must be renewed.")));
	}

	@Test
	void ranksPassagesByScoreAndReportsWeightedTermCoverage() {
		List<RetrievedChunk> results = retriever.retrieve(query("database consistency budget", 5, 0.0));

		assertThat(results).extracting(r -> r.chunk().chunkId()).containsExactly("doc-a-c1", "doc-a-c2");
		assertThat(results).extracting(RetrievedChunk::rank).containsExactly(1, 2);
		assertThat(results.get(0).score()).isGreaterThan(results.get(1).score());
		assertThat(results.get(0).relevance()).isEqualTo(1.0);
		// n=4 chunks: idf(df=1)=ln(1+3.5/1.5), idf(df=2)=ln(2); relevance = (1+idf(budget)) / sum(1+idf(term))
		double rare = 1 + Math.log(1 + 3.5 / 1.5);
		double common = 1 + Math.log(2);
		assertThat(results.get(1).relevance()).isCloseTo(common / (2 * rare + common), within(1e-9));
		assertThat(results.get(1).matchedTerms()).containsExactly("budget");
	}

	@Test
	void minRelevanceDropsPassagesCoveringTooFewQueryTerms() {
		List<RetrievedChunk> results = retriever.retrieve(query("database consistency budget", 5, 0.5));

		assertThat(results).extracting(r -> r.chunk().chunkId()).containsExactly("doc-a-c1");
	}

	@Test
	void documentIdsRestrictTheSearchScope() {
		assertThat(retriever.retrieve(new RetrievalQuery("budget parking", 5, 0.0, Set.of("doc-b"))))
			.extracting(r -> r.chunk().chunkId())
			.containsExactly("doc-b-c2");
		assertThat(retriever.indexedChunkCount(Set.of("doc-b"))).isEqualTo(2);
		assertThat(retriever.indexedChunkCount(Set.of())).isEqualTo(4);
	}

	@Test
	void topKLimitsResultsAndQueriesWithoutTermsReturnNothing() {
		assertThat(retriever.retrieve(query("budget consistency cafeteria parking", 2, 0.0))).hasSize(2);
		assertThat(retriever.retrieve(query("the and of", 5, 0.0))).isEmpty();
		assertThat(retriever.retrieve(query("quantum", 5, 0.0))).isEmpty();
	}

	@Test
	void nearDuplicatePassagesAreReturnedOnlyOnce() {
		retriever.index("doc-c", List.of(chunk("doc-c", 1, "Database consistency is the main budget concern!")));

		List<RetrievedChunk> results = retriever.retrieve(query("database consistency", 5, 0.0));

		assertThat(results).hasSize(1);
		assertThat(results.getFirst().chunk().documentId()).isEqualTo("doc-a");
	}

	@Test
	void removedDocumentsAreNoLongerSearchable() {
		retriever.remove("doc-a");

		assertThat(retriever.retrieve(query("database budget", 5, 0.0))).isEmpty();
		assertThat(retriever.indexedDocumentCount()).isEqualTo(1);
	}

	private static RetrievalQuery query(String text, int topK, double minRelevance) {
		return new RetrievalQuery(text, topK, minRelevance, Set.of());
	}

	private static DocumentChunk chunk(String documentId, int sequence, String content) {
		return new DocumentChunk(documentId + "-c" + sequence, documentId, documentId + ".txt", null, sequence,
				content);
	}

}
