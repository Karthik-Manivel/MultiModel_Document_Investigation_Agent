package com.documind.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.documind.config.RetrievalProperties;
import com.documind.exception.NoDocumentsAvailableException;
import com.documind.model.agent.AgentName;
import com.documind.model.agent.AgentResult;
import com.documind.model.evidence.EvidenceItem;
import com.documind.model.evidence.EvidenceStatus;
import com.documind.model.evidence.ResearchResult;
import com.documind.model.evidence.RetrievalMetadata;
import com.documind.model.evidence.SubQuestionEvidence;
import com.documind.model.investigation.SubQuestion;
import com.documind.retrieval.DocumentRetriever;
import com.documind.retrieval.RetrievalQuery;
import com.documind.retrieval.RetrievedChunk;
import com.documind.util.TextUtils;

import org.springframework.stereotype.Component;

/**
 * Agent 2 - searches the document collection for every sub-question. Deterministic (no LLM): passages are the
 * verbatim retrieved chunks, so evidence can never be fabricated. A chunk retrieved for several sub-questions becomes
 * a single evidence item linked to all of them.
 */
@Component
public class EvidenceResearcherAgent implements Agent<ResearchInput, ResearchResult> {

	private final DocumentRetriever retriever;

	private final RetrievalProperties retrievalProperties;

	public EvidenceResearcherAgent(DocumentRetriever retriever, RetrievalProperties retrievalProperties) {
		this.retriever = retriever;
		this.retrievalProperties = retrievalProperties;
	}

	private static final class EvidenceBuilder {

		final String evidenceId;

		final RetrievedChunk first;

		final String firstSubQuestion;

		final String query;

		final Set<String> subQuestions = new LinkedHashSet<>();

		double bestRelevance;

		EvidenceBuilder(String evidenceId, RetrievedChunk first, String subQuestion, String query) {
			this.evidenceId = evidenceId;
			this.first = first;
			this.firstSubQuestion = subQuestion;
			this.query = query;
			this.subQuestions.add(subQuestion);
			this.bestRelevance = first.relevance();
		}

		EvidenceItem build(String strategy) {
			var chunk = first.chunk();
			return new EvidenceItem(evidenceId, chunk.documentId(), chunk.documentName(), chunk.pageNumber(),
					chunk.content(), firstSubQuestion, List.copyOf(subQuestions), TextUtils.round(bestRelevance, 4),
					new RetrievalMetadata(strategy, chunk.chunkId(), chunk.sequence(), first.rank(),
							TextUtils.round(first.score(), 4), first.matchedTerms(), query));
		}

	}

	@Override
	public AgentName name() {
		return AgentName.EVIDENCE_RESEARCHER;
	}

	@Override
	public AgentResult<ResearchResult> execute(ResearchInput input) {
		int chunksInScope = retriever.indexedChunkCount(input.documentIds());
		if (chunksInScope == 0) {
			throw new NoDocumentsAvailableException("No indexed document content is available to search");
		}
		Map<String, EvidenceBuilder> byChunk = new LinkedHashMap<>();
		List<SubQuestionEvidence> perSubQuestion = new ArrayList<>();
		List<String> warnings = new ArrayList<>();

		for (SubQuestion sq : input.plan().subQuestions()) {
			String query = searchQuery(sq);
			List<RetrievedChunk> results = retriever.retrieve(new RetrievalQuery(query, input.topK(),
					retrievalProperties.minRelevance(), input.documentIds()));
			List<String> evidenceIds = new ArrayList<>();
			for (RetrievedChunk result : results) {
				EvidenceBuilder builder = byChunk.get(result.chunk().chunkId());
				if (builder == null) {
					builder = new EvidenceBuilder("E" + (byChunk.size() + 1), result, sq.id(), query);
					byChunk.put(result.chunk().chunkId(), builder);
				}
				else {
					builder.subQuestions.add(sq.id());
					builder.bestRelevance = Math.max(builder.bestRelevance, result.relevance());
				}
				evidenceIds.add(builder.evidenceId);
			}
			if (evidenceIds.isEmpty()) {
				warnings.add("No evidence found for " + sq.id() + ": " + TextUtils.truncate(sq.question(), 120));
			}
			perSubQuestion.add(new SubQuestionEvidence(sq.id(), sq.question(),
					evidenceIds.isEmpty() ? EvidenceStatus.NO_EVIDENCE : EvidenceStatus.FOUND, evidenceIds, query));
		}
		List<EvidenceItem> evidence = byChunk.values().stream().map(b -> b.build(retriever.strategyName())).toList();
		int documentsSearched = input.documentIds().isEmpty() ? retriever.indexedDocumentCount()
				: input.documentIds().size();
		return new AgentResult<>(new ResearchResult(input.plan().originalQuestion(), perSubQuestion, evidence,
				documentsSearched, chunksInScope, retriever.strategyName()), null, warnings);
	}

	static String searchQuery(SubQuestion sq) {
		return sq.keywords().isEmpty() ? sq.question() : sq.question() + " " + String.join(" ", sq.keywords());
	}

	@Override
	public String describeInput(ResearchInput input) {
		return "%d sub-questions, topK=%d, documents=%s".formatted(input.plan().subQuestions().size(), input.topK(),
				input.documentIds().isEmpty() ? "all" : input.documentIds());
	}

	@Override
	public String describeOutput(ResearchResult result) {
		long withEvidence = result.subQuestionResults()
			.stream()
			.filter(r -> r.status() == EvidenceStatus.FOUND)
			.count();
		return "%d evidence items from %d documents (%d chunks searched); %d of %d sub-questions have evidence"
			.formatted(result.evidence().size(), result.evidence().stream().map(EvidenceItem::documentId).distinct()
				.count(), result.chunksSearched(), withEvidence, result.subQuestionResults().size());
	}

}
