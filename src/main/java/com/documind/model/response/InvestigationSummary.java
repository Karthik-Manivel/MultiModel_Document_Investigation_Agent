package com.documind.model.response;

import com.documind.model.evidence.EvidenceAssessment;
import com.documind.model.investigation.Investigation;
import com.documind.model.investigation.InvestigationStatus;
import java.time.Instant;

public record InvestigationSummary(String investigationId, InvestigationStatus status, String question,
		EvidenceAssessment evidenceAssessment, Instant startedAt, long durationMs) {

	public static InvestigationSummary from(Investigation inv) {
		return new InvestigationSummary(inv.investigationId(), inv.status(), inv.request().question(),
				inv.report() == null ? null : inv.report().evidenceAssessment(), inv.startedAt(), inv.durationMs());
	}

}
