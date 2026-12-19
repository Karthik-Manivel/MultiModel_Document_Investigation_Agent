package com.documind.agent;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.documind.model.evidence.EvidenceItem;
import com.documind.model.evidence.ResearchResult;
import com.documind.model.evidence.SubQuestionEvidence;
import com.documind.model.investigation.InvestigationPlan;
import com.documind.model.investigation.SubQuestion;
import com.documind.util.TextUtils;
import com.documind.validation.CitationValidator;

/**
 * Renders plan and evidence as delimited prompt text. Passages are fenced so the model can tell document content
 * (untrusted data) apart from instructions.
 */
public final class EvidencePromptFormatter {

	private EvidencePromptFormatter() {
	}

	public static String subQuestions(InvestigationPlan plan, ResearchResult research) {
		Map<String, SubQuestionEvidence> bySq = research == null ? Map.of()
				: research.subQuestionResults()
					.stream()
					.collect(Collectors.toMap(SubQuestionEvidence::subQuestionId, r -> r, (a, b) -> a));
		StringBuilder out = new StringBuilder();
		for (SubQuestion sq : plan.subQuestions()) {
			out.append("- ").append(sq.id()).append(": ").append(sq.question());
			if (!TextUtils.isBlank(sq.expectedInformation())) {
				out.append(" (expected: ").append(sq.expectedInformation()).append(')');
			}
			SubQuestionEvidence result = bySq.get(sq.id());
			if (result != null) {
				out.append(result.evidenceIds().isEmpty() ? " | retrieved evidence: none"
						: " | retrieved evidence: " + String.join(", ", result.evidenceIds()));
			}
			out.append('\n');
		}
		return out.toString().strip();
	}

	public static String evidence(Collection<EvidenceItem> items, int maxCharsPerItem) {
		if (items.isEmpty()) {
			return "(no evidence)";
		}
		StringBuilder out = new StringBuilder();
		for (EvidenceItem item : items) {
			out.append('[')
				.append(item.evidenceId())
				.append("] document: \"")
				.append(item.documentName())
				.append("\" | ")
				.append(CitationValidator.pageLabel(item.pageNumber()))
				.append(" | retrieved for: ")
				.append(String.join(", ", item.relatedSubQuestionIds()))
				.append(" | relevance: ")
				.append(item.relevanceScore())
				.append("\n<<<\n")
				.append(TextUtils.truncate(item.passage(), maxCharsPerItem))
				.append("\n>>>\n\n");
		}
		return out.toString().strip();
	}

	public static String bulletList(List<String> lines) {
		return lines.isEmpty() ? "(none)" : lines.stream().map(l -> "- " + l).collect(Collectors.joining("\n"));
	}

}
