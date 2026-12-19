package com.documind.report;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.documind.model.evidence.ConflictSide;
import com.documind.model.evidence.EvidenceConflict;
import com.documind.model.evidence.EvidenceGap;
import com.documind.model.report.InvestigationReport;
import com.documind.model.report.KeyFinding;
import com.documind.model.report.ReportQuestion;
import com.documind.model.report.SourceCitation;
import com.documind.util.TextUtils;

import org.springframework.stereotype.Component;

/** Renders the structured report as Markdown with the nine required sections. */
@Component
public class ReportMarkdownRenderer {

	static final int PASSAGE_PREVIEW_CHARS = 400;

	public String render(InvestigationReport report) {
		Map<String, ReportQuestion> questions = report.investigationQuestions()
			.stream()
			.collect(Collectors.toMap(ReportQuestion::subQuestionId, Function.identity(), (a, b) -> a));
		StringBuilder md = new StringBuilder();
		md.append("# Investigation Report\n\n");
		md.append("**Question:** ").append(TextUtils.singleLine(report.question())).append("  \n");
		md.append("**Evidence assessment:** ").append(report.evidenceAssessment()).append("\n\n");

		md.append("## 1. Executive Summary\n\n").append(report.executiveSummary()).append("\n\n");
		md.append("## 2. Investigation Scope\n\n").append(report.investigationScope()).append("\n\n");

		md.append("## 3. Investigation Questions\n\n");
		md.append("| ID | Sub-question | Status |\n|----|--------------|--------|\n");
		for (ReportQuestion q : report.investigationQuestions()) {
			md.append("| ").append(q.subQuestionId()).append(" | ").append(cell(q.question())).append(" | ")
				.append(q.status()).append(" |\n");
		}
		md.append('\n');

		md.append("## 4. Key Findings\n\n");
		if (report.keyFindings().isEmpty()) {
			md.append("No findings are supported by the available evidence.\n\n");
		}
		for (KeyFinding f : report.keyFindings()) {
			md.append("- **").append(f.findingId()).append("** (").append(f.subQuestionId()).append(", ")
				.append(f.type()).append(", ").append(f.confidence()).append(" confidence) ").append(f.statement())
				.append(' ').append(cite(f.citations())).append('\n');
		}
		if (!report.keyFindings().isEmpty()) {
			md.append('\n');
		}

		md.append("## 5. Detailed Analysis\n\n").append(report.detailedAnalysis()).append("\n\n");

		md.append("## 6. Conflicting Evidence\n\n");
		if (report.conflicts().isEmpty()) {
			md.append("No conflicting evidence was identified.\n\n");
		}
		for (EvidenceConflict c : report.conflicts()) {
			md.append("### ").append(c.conflictId()).append(" (").append(c.subQuestionId()).append("): ")
				.append(c.description()).append("\n\n");
			md.append("- **Side A:** ").append(side(c.sideA())).append('\n');
			md.append("- **Side B:** ").append(side(c.sideB())).append('\n');
			md.append("- **Uncertainty:** ").append(c.uncertaintyNote()).append("\n\n");
		}

		md.append("## 7. Evidence Gaps\n\n");
		if (report.evidenceGaps().isEmpty()) {
			md.append("No evidence gaps were identified.\n\n");
		}
		for (EvidenceGap g : report.evidenceGaps()) {
			md.append("- **").append(g.gapId()).append("**");
			if (g.subQuestionId() != null) {
				ReportQuestion q = questions.get(g.subQuestionId());
				md.append(" (").append(g.subQuestionId()).append(q == null ? "" : ", " + q.status()).append(')');
			}
			md.append(": ").append(g.description()).append('\n');
		}
		if (!report.evidenceGaps().isEmpty()) {
			md.append('\n');
		}

		md.append("## 8. Conclusion\n\n").append(report.conclusion()).append("\n\n");
		if (!report.limitations().isEmpty()) {
			md.append("**Limitations**\n\n");
			report.limitations().forEach(l -> md.append("- ").append(l).append('\n'));
			md.append('\n');
		}

		md.append("## 9. Sources and Citations\n\n");
		if (report.sources().isEmpty()) {
			md.append("No sources were cited.\n");
		}
		for (SourceCitation s : report.sources()) {
			md.append("- **[").append(s.evidenceId()).append("]** ").append(s.documentName()).append(" - ")
				.append(s.pageLabel()).append(" (document `").append(s.documentId()).append("`, chunk `")
				.append(s.chunkId()).append("`, relevance ").append(s.relevanceScore()).append(")\n");
			md.append("  > ").append(TextUtils.truncate(TextUtils.singleLine(s.passage()), PASSAGE_PREVIEW_CHARS))
				.append('\n');
		}
		return md.toString().stripTrailing() + "\n";
	}

	private static String side(ConflictSide side) {
		return side.statement() + " " + cite(side.evidenceIds());
	}

	private static String cite(List<String> ids) {
		return ids.stream().map(id -> "[" + id + "]").collect(Collectors.joining());
	}

	private static String cell(String text) {
		return TextUtils.singleLine(text).replace("|", "\\|");
	}

}
