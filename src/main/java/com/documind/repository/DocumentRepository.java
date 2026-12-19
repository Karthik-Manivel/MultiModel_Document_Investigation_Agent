package com.documind.repository;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.documind.model.document.DocumentChunk;
import com.documind.model.document.StoredDocument;

import org.springframework.stereotype.Repository;

/**
 * In-memory document metadata, extracted content and chunks. Uploaded files are persisted by
 * {@link com.documind.document.DocumentStorage} and re-indexed at startup.
 */
@Repository
public class DocumentRepository {

	private final Map<String, StoredDocument> documents = new ConcurrentHashMap<>();

	private final Map<String, DocumentChunk> chunksById = new ConcurrentHashMap<>();

	public void save(StoredDocument document) {
		StoredDocument previous = documents.put(document.metadata().documentId(), document);
		if (previous != null) {
			previous.chunks().forEach(c -> chunksById.remove(c.chunkId()));
		}
		document.chunks().forEach(c -> chunksById.put(c.chunkId(), c));
	}

	public Optional<StoredDocument> findById(String documentId) {
		return Optional.ofNullable(documents.get(documentId));
	}

	public List<StoredDocument> findAll() {
		return documents.values()
			.stream()
			.sorted(Comparator.comparing((StoredDocument d) -> d.metadata().uploadedAt())
				.thenComparing(d -> d.metadata().documentId()))
			.toList();
	}

	public Optional<StoredDocument> delete(String documentId) {
		StoredDocument removed = documents.remove(documentId);
		if (removed != null) {
			removed.chunks().forEach(c -> chunksById.remove(c.chunkId()));
		}
		return Optional.ofNullable(removed);
	}

	public boolean existsAll(Collection<String> documentIds) {
		return documentIds.stream().allMatch(documents::containsKey);
	}

	public Optional<DocumentChunk> findChunk(String chunkId) {
		return Optional.ofNullable(chunksById.get(chunkId));
	}

	public int count() {
		return documents.size();
	}

}
