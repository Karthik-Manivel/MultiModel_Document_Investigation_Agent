package com.documind.model.response;

import com.documind.model.evidence.EvidenceAssessment;
import com.documind.model.investigation.Investigation;
import com.documind.model.investigation.InvestigationStatus;
import com.documind.model.report.InvestigationReport;

public record InvestigationResponse(String investigationId, InvestigationStatus status, String question,
		EvidenceAssessment evidenceAssessment, long durationMs, String traceUrl, InvestigationReport report) {

	public static InvestigationResponse from(Investigation inv) {
		InvestigationReport report = inv.report();
		return new InvestigationResponse(inv.investigationId(), inv.status(), inv.request().question(),
				report == null ? null : report.evidenceAssessment(), inv.durationMs(),
				"/api/investigations/" + inv.investigationId() + "/trace", report);
	}

}
