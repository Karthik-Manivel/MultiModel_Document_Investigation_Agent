package com.documind.agent;

import com.documind.model.evidence.EvidenceAnalysis;
import com.documind.model.investigation.InvestigationPlan;

public record ReportInput(InvestigationPlan plan, EvidenceAnalysis analysis) {
}
