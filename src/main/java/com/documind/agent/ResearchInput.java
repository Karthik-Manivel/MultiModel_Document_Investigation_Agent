package com.documind.agent;

import java.util.Set;

import com.documind.model.investigation.InvestigationPlan;

/**
 * @param documentIds restricts retrieval to these documents; empty means all documents
 */
public record ResearchInput(InvestigationPlan plan, int topK, Set<String> documentIds) {

	public ResearchInput {
		documentIds = documentIds == null ? Set.of() : Set.copyOf(documentIds);
	}

}
