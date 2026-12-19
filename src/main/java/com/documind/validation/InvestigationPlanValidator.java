package com.documind.validation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.documind.agent.output.PlannerLlmOutput;
import com.documind.exception.AgentOutputValidationException;
import com.documind.model.investigation.InvestigationPlan;
import com.documind.model.investigation.SubQuestion;
import com.documind.retrieval.TextAnalyzer;
import com.documind.util.TextUtils;

import org.springframework.stereotype.Component;

/**
 * Validates and normalizes the planner's output: removes blank and duplicate (or near-duplicate) sub-questions,
 * enforces the sub-question limit, cleans keywords and assigns stable IDs (SQ1, SQ2, ...).
 */
@Component
public class InvestigationPlanValidator {

	static final double NEAR_DUPLICATE_JACCARD = 0.8;

	static final int MAX_KEYWORDS = 10;

	static final int MAX_QUESTION_CHARS = 500;

	public record ValidatedPlan(InvestigationPlan plan, List<String> warnings) {
	}

	public ValidatedPlan validate(String originalQuestion, PlannerLlmOutput output, int maxSubQuestions) {
		List<String> warnings = new ArrayList<>();
		List<SubQuestion> accepted = new ArrayList<>();
		List<Set<String>> acceptedTerms = new ArrayList<>();
		Set<String> acceptedNormalized = new HashSet<>();
		int candidates = output.subQuestions() == null ? 0 : output.subQuestions().size();

		for (PlannerLlmOutput.PlannedSubQuestion candidate : output.subQuestions() == null
				? List.<PlannerLlmOutput.PlannedSubQuestion>of() : output.subQuestions()) {
			if (candidate == null || TextUtils.isBlank(candidate.question())) {
				warnings.add("Dropped a blank sub-question");
				continue;
			}
			String question = TextUtils.truncate(TextUtils.singleLine(candidate.question()), MAX_QUESTION_CHARS);
			String normalized = question.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
			Set<String> terms = new HashSet<>(TextAnalyzer.tokenize(question));
			boolean duplicate = acceptedNormalized.contains(normalized) || acceptedTerms.stream()
				.anyMatch(existing -> jaccard(existing, terms) >= NEAR_DUPLICATE_JACCARD);
			if (duplicate) {
				warnings.add("Dropped duplicate sub-question: " + question);
				continue;
			}
			if (accepted.size() >= maxSubQuestions) {
				warnings.add("Dropped sub-question beyond the limit of " + maxSubQuestions + ": " + question);
				continue;
			}
			acceptedNormalized.add(normalized);
			acceptedTerms.add(terms);
			accepted.add(new SubQuestion("SQ" + (accepted.size() + 1), question,
					TextUtils.isBlank(candidate.expectedInformation()) ? null
							: TextUtils.singleLine(candidate.expectedInformation()),
					cleanKeywords(candidate.keywords())));
		}
		if (accepted.isEmpty()) {
			throw new AgentOutputValidationException(
					"Investigation plan contains no usable sub-questions (" + candidates + " candidates)", warnings);
		}
		String intent = TextUtils.isBlank(output.intent()) ? originalQuestion : TextUtils.singleLine(output.intent());
		List<String> objectives = output.objectives() == null ? List.of()
				: output.objectives().stream().filter(o -> !TextUtils.isBlank(o)).map(TextUtils::singleLine).toList();
		return new ValidatedPlan(new InvestigationPlan(originalQuestion, intent, objectives, accepted), warnings);
	}

	private static List<String> cleanKeywords(List<String> keywords) {
		if (keywords == null) {
			return List.of();
		}
		Set<String> cleaned = new LinkedHashSet<>();
		for (String keyword : keywords) {
			if (!TextUtils.isBlank(keyword) && cleaned.size() < MAX_KEYWORDS) {
				cleaned.add(TextUtils.truncate(TextUtils.singleLine(keyword), 60));
			}
		}
		return List.copyOf(cleaned);
	}

	static double jaccard(Set<String> a, Set<String> b) {
		if (a.isEmpty() || b.isEmpty()) {
			return 0.0;
		}
		long intersection = a.stream().filter(b::contains).count();
		return (double) intersection / (a.size() + b.size() - intersection);
	}

}
