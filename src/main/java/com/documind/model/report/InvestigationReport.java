package com.documind.model.report;

import com.documind.model.evidence.EvidenceAssessment;
import com.documind.model.evidence.EvidenceConflict;
import com.documind.model.evidence.EvidenceGap;
import java.util.List;

public record InvestigationReport(String question, String executiveSummary, String investigationScope,
		List<ReportQuestion> investigationQuestions, List<KeyFinding> keyFindings, String detailedAnalysis,
		List<EvidenceConflict> conflicts, List<EvidenceGap> evidenceGaps, String conclusion,
		EvidenceAssessment evidenceAssessment, List<SourceCitation> sources, List<String> limitations,
		String markdown) {

	public InvestigationReport {
		investigationQuestions = List.copyOf(investigationQuestions);
		keyFindings = List.copyOf(keyFindings);
		conflicts = List.copyOf(conflicts);
		evidenceGaps = List.copyOf(evidenceGaps);
		sources = List.copyOf(sources);
		limitations = List.copyOf(limitations);
	}

	public InvestigationReport withMarkdown(String markdown) {
		return new InvestigationReport(question, executiveSummary, investigationScope, investigationQuestions,
				keyFindings, detailedAnalysis, conflicts, evidenceGaps, conclusion, evidenceAssessment, sources,
				limitations, markdown);
	}

}
