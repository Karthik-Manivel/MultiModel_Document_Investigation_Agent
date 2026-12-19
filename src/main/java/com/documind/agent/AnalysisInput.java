package com.documind.agent;

import com.documind.model.evidence.ResearchResult;
import com.documind.model.investigation.InvestigationPlan;

public record AnalysisInput(InvestigationPlan plan, ResearchResult research) {
}
