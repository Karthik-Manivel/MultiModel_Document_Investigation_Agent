package com.documind.validation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.documind.model.document.DocumentChunk;
import com.documind.model.evidence.EvidenceItem;
import com.documind.model.report.SourceCitation;
import com.documind.repository.DocumentRepository;

import org.springframework.stereotype.Component;

/**
 * Citation integrity: citations are built from retrieved evidence (never from LLM text) and each passage is verified
 * against the stored document chunk it came from. Inline citations in generated text are rewritten so that only
 * verified evidence IDs remain.
 */
@Component
public class CitationValidator {

	static final Pattern INLINE_CITATION = Pattern
		.compile("\\[\\s*([Ee]\\d+(?:\\s*[,;]\\s*[Ee]\\d+)*)\\s*]");

	private static final Pattern ID_SEPARATOR = Pattern.compile("\\s*[,;]\\s*");

	private final DocumentRepository documentRepository;

	public CitationValidator(DocumentRepository documentRepository) {
		this.documentRepository = documentRepository;
	}

	/** Result of sanitizing generated text: unknown citations removed, valid ones normalized to {@code [E1][E2]}. */
	public record SanitizedText(String text, Set<String> citedIds, List<String> removedIds) {
	}

	/** Builds a citation for each evidence item, flagging passages that cannot be traced back to a stored chunk. */
	public Map<String, SourceCitation> buildCitations(Collection<EvidenceItem> evidence) {
		Map<String, SourceCitation> citations = new LinkedHashMap<>();
		for (EvidenceItem item : evidence) {
			citations.put(item.evidenceId(), new SourceCitation(item.evidenceId(), item.documentId(),
					item.documentName(), item.pageNumber(), pageLabel(item.pageNumber()),
					item.retrievalMetadata() == null ? null : item.retrievalMetadata().chunkId(), item.passage(),
					item.relevanceScore(), isVerified(item)));
		}
		return citations;
	}

	boolean isVerified(EvidenceItem item) {
		if (item.retrievalMetadata() == null || item.retrievalMetadata().chunkId() == null) {
			return false;
		}
		DocumentChunk chunk = documentRepository.findChunk(item.retrievalMetadata().chunkId()).orElse(null);
		return chunk != null && chunk.documentId().equals(item.documentId())
				&& Objects.equals(chunk.pageNumber(), item.pageNumber()) && chunk.content().equals(item.passage());
	}

	public SanitizedText sanitize(String text, Set<String> allowedIds) {
		if (text == null) {
			return new SanitizedText("", Set.of(), List.of());
		}
		Set<String> cited = new LinkedHashSet<>();
		List<String> removed = new ArrayList<>();
		Matcher matcher = INLINE_CITATION.matcher(text);
		StringBuilder out = new StringBuilder();
		while (matcher.find()) {
			StringBuilder replacement = new StringBuilder();
			for (String raw : ID_SEPARATOR.split(matcher.group(1).strip())) {
				String id = EvidenceIds.normalize(raw);
				if (allowedIds.contains(id)) {
					cited.add(id);
					replacement.append('[').append(id).append(']');
				}
				else {
					removed.add(id);
				}
			}
			matcher.appendReplacement(out, Matcher.quoteReplacement(replacement.toString()));
		}
		matcher.appendTail(out);
		String cleaned = out.toString().replaceAll("[ \\t]+([.,;:])", "$1").replaceAll("[ \\t]{2,}", " ").strip();
		return new SanitizedText(cleaned, cited, removed);
	}

	public static String pageLabel(Integer pageNumber) {
		return pageNumber == null ? "Page unavailable" : "Page " + pageNumber;
	}

}
