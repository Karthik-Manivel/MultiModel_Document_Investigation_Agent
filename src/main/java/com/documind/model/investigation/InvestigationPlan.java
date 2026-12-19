package com.documind.model.investigation;

import java.util.List;

public record InvestigationPlan(String originalQuestion, String intent, List<String> objectives,
		List<SubQuestion> subQuestions) {

	public InvestigationPlan {
		objectives = objectives == null ? List.of() : List.copyOf(objectives);
		subQuestions = subQuestions == null ? List.of() : List.copyOf(subQuestions);
	}

}
