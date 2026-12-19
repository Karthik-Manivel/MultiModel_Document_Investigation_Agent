package com.documind.service;

import java.util.List;

import com.documind.config.InvestigationProperties;
import com.documind.config.RetrievalProperties;
import com.documind.exception.DocumentNotFoundException;
import com.documind.exception.InvestigationFailedException;
import com.documind.exception.InvestigationNotFoundException;
import com.documind.exception.NoDocumentsAvailableException;
import com.documind.model.investigation.Investigation;
import com.documind.model.investigation.InvestigationStatus;
import com.documind.model.request.InvestigationRequest;
import com.documind.orchestrator.InvestigationOrchestrator;
import com.documind.repository.DocumentRepository;
import com.documind.repository.InvestigationRepository;
import com.documind.util.IdGenerator;

import org.springframework.stereotype.Service;

@Service
public class InvestigationService {

	private final InvestigationOrchestrator orchestrator;

	private final InvestigationRepository investigations;

	private final DocumentRepository documents;

	private final IdGenerator idGenerator;

	private final InvestigationProperties investigationProperties;

	private final RetrievalProperties retrievalProperties;

	public InvestigationService(InvestigationOrchestrator orchestrator, InvestigationRepository investigations,
			DocumentRepository documents, IdGenerator idGenerator, InvestigationProperties investigationProperties,
			RetrievalProperties retrievalProperties) {
		this.orchestrator = orchestrator;
		this.investigations = investigations;
		this.documents = documents;
		this.idGenerator = idGenerator;
		this.investigationProperties = investigationProperties;
		this.retrievalProperties = retrievalProperties;
	}

	/**
	 * Runs an investigation synchronously.
	 * @throws InvestigationFailedException when an agent fails; the failed investigation and its trace remain
	 * available through {@link #get(String)}
	 */
	public Investigation investigate(InvestigationRequest request) {
		InvestigationRequest resolved = request.withDefaults(investigationProperties.defaultMaxSubQuestions(),
				retrievalProperties.defaultTopK());
		if (documents.count() == 0) {
			throw new NoDocumentsAvailableException(
					"No documents have been uploaded. Upload documents with POST /api/documents/upload first.");
		}
		List<String> missing = resolved.documentIds().stream().filter(id -> documents.findById(id).isEmpty()).toList();
		if (!missing.isEmpty()) {
			throw new DocumentNotFoundException(String.join(", ", missing));
		}
		Investigation investigation = orchestrator.investigate(idGenerator.newInvestigationId(), resolved);
		if (investigation.status() == InvestigationStatus.FAILED) {
			throw new InvestigationFailedException(investigation);
		}
		return investigation;
	}

	public Investigation get(String investigationId) {
		return investigations.findById(investigationId)
			.orElseThrow(() -> new InvestigationNotFoundException(investigationId));
	}

	public List<Investigation> list() {
		return investigations.findAll();
	}

}
