package com.documind;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.documind.model.evidence.EvidenceItem;
import com.documind.model.evidence.EvidenceStatus;
import com.documind.model.evidence.ResearchResult;
import com.documind.model.evidence.RetrievalMetadata;
import com.documind.model.evidence.SubQuestionEvidence;
import com.documind.model.investigation.InvestigationPlan;
import com.documind.model.investigation.SubQuestion;

/** Small builders for agent/validator unit tests. */
public final class TestFixtures {

	public static final String QUESTION = "What are the risks of the migration?";

	private TestFixtures() {
	}

	/** A plan with sub-questions SQ1..SQn. */
	public static InvestigationPlan plan(String... questions) {
		List<SubQuestion> subQuestions = new ArrayList<>();
		for (int i = 0; i < questions.length; i++) {
			subQuestions.add(new SubQuestion("SQ" + (i + 1), questions[i], null, List.of()));
		}
		return new InvestigationPlan(QUESTION, "Understand migration risks", List.of(), subQuestions);
	}

	public static EvidenceItem evidence(String evidenceId, String subQuestionId, String documentId, Integer page,
			String passage) {
		return new EvidenceItem(evidenceId, documentId, documentId + ".txt", page, passage, subQuestionId,
				List.of(subQuestionId), 0.8,
				new RetrievalMetadata("local-bm25", documentId + "-c" + evidenceId, 1, 1, 2.5, List.of(), "query"));
	}

	/** Research where each sub-question of the plan is FOUND when it has evidence, NO_EVIDENCE otherwise. */
	public static ResearchResult research(InvestigationPlan plan, EvidenceItem... evidence) {
		List<SubQuestionEvidence> results = plan.subQuestions().stream().map(sq -> {
			List<String> ids = Arrays.stream(evidence)
				.filter(e -> e.subQuestionId().equals(sq.id()))
				.map(EvidenceItem::evidenceId)
				.toList();
			return new SubQuestionEvidence(sq.id(), sq.question(),
					ids.isEmpty() ? EvidenceStatus.NO_EVIDENCE : EvidenceStatus.FOUND, ids, sq.question());
		}).toList();
		return new ResearchResult(plan.originalQuestion(), results, List.of(evidence), 2, 10, "local-bm25");
	}

}
