package com.documind.model.report;

import com.documind.model.evidence.ConfidenceLevel;
import com.documind.model.evidence.FindingType;
import java.util.List;

public record KeyFinding(String findingId, String subQuestionId, String statement, FindingType type,
		ConfidenceLevel confidence, List<String> citations) {

	public KeyFinding {
		citations = List.copyOf(citations);
	}

}
