package com.documind.model.evidence;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

public record ResearchResult(String originalQuestion, List<SubQuestionEvidence> subQuestionResults,
		List<EvidenceItem> evidence, int documentsSearched, int chunksSearched, String retrievalStrategy) {

	public ResearchResult {
		subQuestionResults = List.copyOf(subQuestionResults);
		evidence = List.copyOf(evidence);
	}

	public Map<String, EvidenceItem> evidenceById() {
		return evidence.stream()
			.collect(Collectors.toUnmodifiableMap(EvidenceItem::evidenceId, Function.identity()));
	}

	public Optional<EvidenceItem> findEvidence(String evidenceId) {
		return evidence.stream().filter(e -> e.evidenceId().equals(evidenceId)).findFirst();
	}

	public boolean hasEvidence() {
		return !evidence.isEmpty();
	}

}
