package com.documind.retrieval;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import com.documind.config.RetrievalProperties;
import com.documind.model.document.DocumentChunk;

import org.springframework.stereotype.Component;

/**
 * In-memory BM25 keyword retriever. Statistics (document frequency, average length) are computed over the chunks
 * in scope for each query, so restricting a search to specific documents yields correct BM25 weights.
 *
 * <p>
 * Passages are ranked by BM25 score. The 0..1 relevance used for the {@code minRelevance} threshold is the weighted
 * share of query terms present in the passage (each term weighted {@code 1 + idf}). Unlike a normalized BM25 score it
 * stays meaningful for very small corpora, where terms shared by every chunk have an IDF close to zero.
 */
@Component
public class LocalDocumentRetriever implements DocumentRetriever {

	static final String STRATEGY = "local-bm25";

	private static final double NEAR_DUPLICATE_JACCARD = 0.9;

	private final double k1;

	private final double b;

	private final ReadWriteLock lock = new ReentrantReadWriteLock();

	private final Map<String, List<IndexedChunk>> chunksByDocument = new LinkedHashMap<>();

	private record IndexedChunk(DocumentChunk chunk, Map<String, Integer> termFrequencies, int length,
			Set<String> terms) {
	}

	public LocalDocumentRetriever(RetrievalProperties properties) {
		this.k1 = properties.bm25K1();
		this.b = properties.bm25B();
	}

	@Override
	public void index(String documentId, List<DocumentChunk> chunks) {
		List<IndexedChunk> indexed = chunks.stream().map(LocalDocumentRetriever::analyze).toList();
		lock.writeLock().lock();
		try {
			chunksByDocument.put(documentId, indexed);
		}
		finally {
			lock.writeLock().unlock();
		}
	}

	@Override
	public void remove(String documentId) {
		lock.writeLock().lock();
		try {
			chunksByDocument.remove(documentId);
		}
		finally {
			lock.writeLock().unlock();
		}
	}

	@Override
	public List<RetrievedChunk> retrieve(RetrievalQuery query) {
		List<String> queryTerms = new ArrayList<>(new LinkedHashSet<>(TextAnalyzer.tokenize(query.text())));
		if (queryTerms.isEmpty()) {
			return List.of();
		}
		List<IndexedChunk> scope = scope(query.documentIds());
		if (scope.isEmpty()) {
			return List.of();
		}

		int n = scope.size();
		double avgLength = scope.stream().mapToInt(IndexedChunk::length).average().orElse(1.0);
		Map<String, Double> idf = new HashMap<>();
		for (String term : queryTerms) {
			long df = scope.stream().filter(c -> c.terms().contains(term)).count();
			idf.put(term, Math.log(1.0 + (n - df + 0.5) / (df + 0.5)));
		}
		double totalWeight = queryTerms.stream().mapToDouble(t -> 1.0 + idf.get(t)).sum();

		List<RetrievedChunk> scored = new ArrayList<>();
		for (IndexedChunk candidate : scope) {
			double score = 0;
			double matchedWeight = 0;
			List<String> matched = new ArrayList<>();
			for (String term : queryTerms) {
				int tf = candidate.termFrequencies().getOrDefault(term, 0);
				if (tf == 0) {
					continue;
				}
				matched.add(term);
				matchedWeight += 1.0 + idf.get(term);
				double norm = tf + k1 * (1 - b + b * candidate.length() / Math.max(avgLength, 1.0));
				score += idf.get(term) * (tf * (k1 + 1)) / norm;
			}
			double relevance = Math.min(1.0, matchedWeight / totalWeight);
			if (!matched.isEmpty() && relevance >= query.minRelevance()) {
				scored.add(new RetrievedChunk(candidate.chunk(), score, relevance, matched, 0));
			}
		}
		scored.sort(Comparator.comparingDouble(RetrievedChunk::score)
			.reversed()
			.thenComparing(r -> r.chunk().documentId())
			.thenComparingInt(r -> r.chunk().sequence()));

		List<RetrievedChunk> results = new ArrayList<>();
		List<Set<String>> accepted = new ArrayList<>();
		for (RetrievedChunk candidate : scored) {
			if (results.size() >= query.topK()) {
				break;
			}
			Set<String> terms = new HashSet<>(TextAnalyzer.tokenize(candidate.chunk().content()));
			if (accepted.stream().anyMatch(existing -> jaccard(existing, terms) >= NEAR_DUPLICATE_JACCARD)) {
				continue;
			}
			accepted.add(terms);
			results.add(new RetrievedChunk(candidate.chunk(), candidate.score(), candidate.relevance(),
					candidate.matchedTerms(), results.size() + 1));
		}
		return results;
	}

	@Override
	public int indexedDocumentCount() {
		lock.readLock().lock();
		try {
			return chunksByDocument.size();
		}
		finally {
			lock.readLock().unlock();
		}
	}

	@Override
	public int indexedChunkCount(Collection<String> documentIds) {
		return scope(documentIds == null ? Set.of() : Set.copyOf(documentIds)).size();
	}

	@Override
	public String strategyName() {
		return STRATEGY;
	}

	private List<IndexedChunk> scope(Set<String> documentIds) {
		lock.readLock().lock();
		try {
			List<IndexedChunk> scope = new ArrayList<>();
			chunksByDocument.forEach((id, chunks) -> {
				if (documentIds.isEmpty() || documentIds.contains(id)) {
					scope.addAll(chunks);
				}
			});
			return scope;
		}
		finally {
			lock.readLock().unlock();
		}
	}

	private static IndexedChunk analyze(DocumentChunk chunk) {
		List<String> tokens = TextAnalyzer.tokenize(chunk.content());
		Map<String, Integer> tf = new HashMap<>();
		tokens.forEach(t -> tf.merge(t, 1, Integer::sum));
		return new IndexedChunk(chunk, Map.copyOf(tf), tokens.size(), Set.copyOf(tf.keySet()));
	}

	private static double jaccard(Set<String> a, Set<String> b) {
		if (a.isEmpty() && b.isEmpty()) {
			return 1.0;
		}
		long intersection = a.stream().filter(b::contains).count();
		return (double) intersection / (a.size() + b.size() - intersection);
	}

}
