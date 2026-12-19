package com.documind.validation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.documind.agent.output.AnalystLlmOutput;
import com.documind.exception.AgentOutputValidationException;
import com.documind.model.evidence.ConfidenceLevel;
import com.documind.model.evidence.ConflictSide;
import com.documind.model.evidence.EvidenceAnalysis;
import com.documind.model.evidence.EvidenceAssessment;
import com.documind.model.evidence.EvidenceConflict;
import com.documind.model.evidence.EvidenceGap;
import com.documind.model.evidence.EvidenceItem;
import com.documind.model.evidence.EvidenceStatus;
import com.documind.model.evidence.FindingType;
import com.documind.model.evidence.ResearchResult;
import com.documind.model.evidence.SubQuestionEvidence;
import com.documind.model.evidence.SupportedFinding;
import com.documind.model.evidence.UnansweredQuestion;
import com.documind.model.investigation.InvestigationPlan;
import com.documind.model.investigation.SubQuestion;
import com.documind.util.TextUtils;

import org.springframework.stereotype.Component;

/**
 * Enforces the analyst's output contract against the evidence actually retrieved:
 * <ul>
 * <li>findings citing unknown evidence IDs are rejected (and the whole output is rejected - retryable - when every
 * finding is unsupported);</li>
 * <li>conflicts must cite valid evidence on both sides;</li>
 * <li>a sub-question counts as answered only when a validated finding or conflict covers it, otherwise it is
 * reported as unanswered with an evidence gap;</li>
 * <li>the overall assessment can never be stronger than the validated coverage supports.</li>
 * </ul>
 */
@Component
public class EvidenceAnalysisValidator {

	public EvidenceAnalysis validate(InvestigationPlan plan, ResearchResult research, AnalystLlmOutput output) {
		List<String> warnings = new ArrayList<>();
		Map<String, EvidenceItem> evidence = research.evidenceById();
		Set<String> subQuestionIds = subQuestionIds(plan);

		List<SupportedFinding> findings = new ArrayList<>();
		List<String> rejectedFindings = new ArrayList<>();
		for (AnalystLlmOutput.Finding finding : output.findings()) {
			if (finding == null) {
				continue;
			}
			List<String> unknown = new ArrayList<>();
			List<String> ids = EvidenceIds.partition(finding.evidenceIds(), evidence::containsKey, unknown);
			if (!unknown.isEmpty()) {
				warnings.add("Finding cites unknown evidence IDs " + unknown + ": "
						+ TextUtils.truncate(finding.statement(), 120));
			}
			if (ids.isEmpty()) {
				rejectedFindings.add("Rejected finding without valid evidence: "
						+ TextUtils.truncate(finding.statement(), 160));
				continue;
			}
			String subQuestionId = resolveSubQuestion(finding.subQuestionId(), ids, subQuestionIds, evidence);
			findings.add(new SupportedFinding("F" + (findings.size() + 1), subQuestionId,
					TextUtils.singleLine(finding.statement()),
					finding.type() == null ? FindingType.INTERPRETATION : finding.type(),
					finding.confidence() == null ? ConfidenceLevel.LOW : finding.confidence(), ids));
		}
		warnings.addAll(rejectedFindings);

		List<EvidenceConflict> conflicts = new ArrayList<>();
		for (AnalystLlmOutput.Conflict conflict : output.conflicts()) {
			if (conflict == null) {
				continue;
			}
			List<String> unknown = new ArrayList<>();
			List<String> sideA = EvidenceIds.partition(conflict.sideA().evidenceIds(), evidence::containsKey, unknown);
			List<String> sideB = EvidenceIds.partition(conflict.sideB().evidenceIds(), evidence::containsKey, unknown);
			if (sideA.isEmpty() || sideB.isEmpty()) {
				warnings.add("Rejected conflict without valid evidence on both sides: "
						+ TextUtils.truncate(conflict.description(), 160));
				continue;
			}
			if (!unknown.isEmpty()) {
				warnings.add("Conflict cites unknown evidence IDs " + unknown + ": "
						+ TextUtils.truncate(conflict.description(), 120));
			}
			List<String> all = new ArrayList<>(sideA);
			all.addAll(sideB);
			String subQuestionId = resolveSubQuestion(conflict.subQuestionId(), all, subQuestionIds, evidence);
			conflicts.add(new EvidenceConflict("C" + (conflicts.size() + 1), subQuestionId,
					TextUtils.singleLine(conflict.description()),
					new ConflictSide(TextUtils.singleLine(conflict.sideA().statement()), sideA),
					new ConflictSide(TextUtils.singleLine(conflict.sideB().statement()), sideB),
					TextUtils.isBlank(conflict.uncertaintyNote())
							? "The documents disagree; the evidence does not establish which claim is correct."
							: TextUtils.singleLine(conflict.uncertaintyNote())));
		}

		boolean llmClaimedSupport = !output.findings().isEmpty() || !output.conflicts().isEmpty();
		if (llmClaimedSupport && findings.isEmpty() && conflicts.isEmpty()) {
			throw new AgentOutputValidationException(
					"Evidence analysis cites no valid evidence IDs; every finding and conflict was rejected",
					warnings);
		}

		Set<String> answered = new LinkedHashSet<>();
		findings.forEach(f -> answered.add(f.subQuestionId()));
		conflicts.forEach(c -> answered.add(c.subQuestionId()));

		Map<String, String> llmReasons = new HashMap<>();
		for (AnalystLlmOutput.Unanswered unanswered : output.unansweredQuestions()) {
			if (unanswered != null && subQuestionIds.contains(normalizeSq(unanswered.subQuestionId()))
					&& !TextUtils.isBlank(unanswered.reason())) {
				llmReasons.put(normalizeSq(unanswered.subQuestionId()), TextUtils.singleLine(unanswered.reason()));
			}
		}
		Map<String, SubQuestionEvidence> evidenceBySq = new HashMap<>();
		research.subQuestionResults().forEach(r -> evidenceBySq.put(r.subQuestionId(), r));

		List<UnansweredQuestion> unansweredQuestions = new ArrayList<>();
		for (SubQuestion sq : plan.subQuestions()) {
			if (answered.contains(sq.id())) {
				continue;
			}
			SubQuestionEvidence sqEvidence = evidenceBySq.get(sq.id());
			String reason = sqEvidence != null && sqEvidence.status() == EvidenceStatus.NO_EVIDENCE
					? "No relevant passages were found in the documents."
					: llmReasons.getOrDefault(sq.id(), "The retrieved passages do not support an answer.");
			unansweredQuestions.add(new UnansweredQuestion(sq.id(), sq.question(), reason));
		}

		List<EvidenceGap> gaps = new ArrayList<>();
		Set<String> gapSubQuestions = new LinkedHashSet<>();
		for (AnalystLlmOutput.Gap gap : output.evidenceGaps()) {
			if (gap == null) {
				continue;
			}
			String sq = normalizeSq(gap.subQuestionId());
			String subQuestionId = subQuestionIds.contains(sq) ? sq : null;
			gaps.add(new EvidenceGap("G" + (gaps.size() + 1), subQuestionId, TextUtils.singleLine(gap.description())));
			if (subQuestionId != null) {
				gapSubQuestions.add(subQuestionId);
			}
		}
		for (UnansweredQuestion unanswered : unansweredQuestions) {
			if (!gapSubQuestions.contains(unanswered.subQuestionId())) {
				gaps.add(new EvidenceGap("G" + (gaps.size() + 1), unanswered.subQuestionId(),
						"No supported answer for: " + unanswered.question() + " " + unanswered.reason()));
			}
		}

		EvidenceAssessment ceiling = answered.isEmpty() ? EvidenceAssessment.INSUFFICIENT
				: unansweredQuestions.isEmpty() ? EvidenceAssessment.SUFFICIENT
						: EvidenceAssessment.PARTIALLY_SUFFICIENT;
		EvidenceAssessment reported = output.overallEvidenceAssessment() == null ? ceiling
				: output.overallEvidenceAssessment();
		EvidenceAssessment assessment = reported.atMost(ceiling);
		String rationale = TextUtils.isBlank(output.assessmentRationale()) ? defaultRationale(answered.size(),
				plan.subQuestions().size()) : TextUtils.singleLine(output.assessmentRationale());
		if (assessment != reported) {
			warnings.add("Assessment lowered from " + reported + " to " + assessment + ": validated evidence covers "
					+ answered.size() + " of " + plan.subQuestions().size() + " sub-questions");
			rationale = defaultRationale(answered.size(), plan.subQuestions().size()) + " " + rationale;
		}
		return new EvidenceAnalysis(findings, conflicts, gaps, unansweredQuestions, assessment, rationale, warnings,
				research);
	}

	/** Deterministic analysis used when retrieval found nothing: there is nothing for an LLM to analyze. */
	public EvidenceAnalysis noEvidence(InvestigationPlan plan, ResearchResult research) {
		List<UnansweredQuestion> unanswered = plan.subQuestions()
			.stream()
			.map(sq -> new UnansweredQuestion(sq.id(), sq.question(), "No relevant passages were found in the documents."))
			.toList();
		List<EvidenceGap> gaps = new ArrayList<>();
		for (SubQuestion sq : plan.subQuestions()) {
			gaps.add(new EvidenceGap("G" + (gaps.size() + 1), sq.id(),
					"The documents contain no passages relevant to: " + sq.question()));
		}
		return new EvidenceAnalysis(List.of(), List.of(), gaps, unanswered, EvidenceAssessment.INSUFFICIENT,
				"No relevant evidence was retrieved from " + research.documentsSearched()
						+ " searched document(s) for any sub-question.",
				List.of(), research);
	}

	private static String defaultRationale(int answered, int total) {
		return "Validated evidence supports " + answered + " of " + total + " sub-questions.";
	}

	private static Set<String> subQuestionIds(InvestigationPlan plan) {
		Set<String> ids = new LinkedHashSet<>();
		plan.subQuestions().forEach(sq -> ids.add(sq.id()));
		return ids;
	}

	private static String normalizeSq(String raw) {
		return raw == null ? "" : raw.strip().toUpperCase(java.util.Locale.ROOT);
	}

	/** Uses the LLM's sub-question when valid, otherwise the sub-question that retrieved the first cited passage. */
	private static String resolveSubQuestion(String raw, List<String> evidenceIds, Set<String> known,
			Map<String, EvidenceItem> evidence) {
		String normalized = normalizeSq(raw);
		if (known.contains(normalized)) {
			return normalized;
		}
		return evidence.get(evidenceIds.get(0)).subQuestionId();
	}

}
