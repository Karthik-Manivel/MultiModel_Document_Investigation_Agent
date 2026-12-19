package com.documind.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.documind.config.StorageProperties;
import com.documind.document.DocumentParser;
import com.documind.document.DocumentStorage;
import com.documind.document.SupportedDocumentFormat;
import com.documind.exception.DocuMindException;
import com.documind.exception.DocumentNotFoundException;
import com.documind.exception.DocumentProcessingException;
import com.documind.exception.FileTooLargeException;
import com.documind.exception.InvalidDocumentException;
import com.documind.exception.UnsupportedDocumentFormatException;
import com.documind.model.document.DocumentChunk;
import com.documind.model.document.DocumentIngestionStatus;
import com.documind.model.document.DocumentMetadata;
import com.documind.model.document.ExtractedDocument;
import com.documind.model.document.PageContent;
import com.documind.model.document.StoredDocument;
import com.documind.repository.DocumentRepository;
import com.documind.retrieval.DocumentChunker;
import com.documind.retrieval.DocumentRetriever;
import com.documind.util.IdGenerator;
import com.documind.util.TextUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Document ingestion pipeline: validate → store → extract (Tika) → chunk → index (BM25).
 */
@Service
public class DocumentService {

	private static final Logger log = LoggerFactory.getLogger(DocumentService.class);

	private static final int PREVIEW_CHARS = 1000;

	private final DocumentParser parser;

	private final DocumentStorage storage;

	private final DocumentChunker chunker;

	private final DocumentRetriever retriever;

	private final DocumentRepository repository;

	private final IdGenerator idGenerator;

	private final StorageProperties storageProperties;

	private final Clock clock;

	public DocumentService(DocumentParser parser, DocumentStorage storage, DocumentChunker chunker,
			DocumentRetriever retriever, DocumentRepository repository, IdGenerator idGenerator,
			StorageProperties storageProperties, Clock clock) {
		this.parser = parser;
		this.storage = storage;
		this.chunker = chunker;
		this.retriever = retriever;
		this.repository = repository;
		this.idGenerator = idGenerator;
		this.storageProperties = storageProperties;
		this.clock = clock;
	}

	public DocumentMetadata upload(MultipartFile file) {
		if (file == null || file.isEmpty()) {
			throw new InvalidDocumentException("No file content received; send a non-empty multipart field 'file'");
		}
		byte[] content;
		try {
			content = file.getBytes();
		}
		catch (IOException ex) {
			throw new InvalidDocumentException("Could not read uploaded file: " + ex.getMessage());
		}
		return ingest(file.getOriginalFilename(), content);
	}

	public DocumentMetadata ingest(String originalFilename, byte[] content) {
		String filename = DocumentStorage.sanitizeFilename(originalFilename);
		if (content == null || content.length == 0) {
			throw new InvalidDocumentException("Document '" + filename + "' is empty");
		}
		long maxBytes = storageProperties.maxFileSize().toBytes();
		if (content.length > maxBytes) {
			throw new FileTooLargeException("Document '%s' is %d bytes; the limit is %d bytes"
				.formatted(filename, content.length, maxBytes));
		}
		SupportedDocumentFormat format = SupportedDocumentFormat.fromFilename(filename)
			.orElseThrow(() -> new UnsupportedDocumentFormatException("Unsupported file type for '" + filename
					+ "'. Supported formats: " + SupportedDocumentFormat.supportedExtensions()));
		String detected = parser.detectContentType(content, filename);
		if (!format.acceptsDetectedType(detected)) {
			throw new UnsupportedDocumentFormatException("File '%s' has extension %s but its content was detected as %s"
				.formatted(filename, format.name(), detected));
		}

		String documentId = idGenerator.newDocumentId();
		Path stored = storage.store(documentId, filename, content);
		try {
			StoredDocument document = process(documentId, filename, format, content.length, Instant.now(clock),
					stored, content);
			log.info("Indexed document {} '{}' ({} bytes, {} chunks, pages known: {})", documentId, filename,
					content.length, document.chunks().size(), document.metadata().pageNumbersAvailable());
			return document.metadata();
		}
		catch (RuntimeException ex) {
			storage.delete(stored);
			throw ex;
		}
	}

	private StoredDocument process(String documentId, String filename, SupportedDocumentFormat format, long size,
			Instant uploadedAt, Path stored, byte[] content) {
		ExtractedDocument extracted = parser.parse(content, filename);
		if (extracted.isBlank()) {
			throw new DocumentProcessingException("No extractable text found in '" + filename
					+ "' (scanned/image-only documents are not supported)", null);
		}
		List<DocumentChunk> chunks = chunker.chunk(documentId, filename, extracted.pages());
		if (chunks.isEmpty()) {
			throw new DocumentProcessingException("Document '" + filename + "' produced no searchable chunks", null);
		}
		Integer pageCount = extracted.pageNumbersAvailable() ? (int) extracted.pages()
			.stream()
			.map(PageContent::pageNumber)
			.distinct()
			.count() : null;
		DocumentMetadata metadata = new DocumentMetadata(documentId, filename, format.contentType(), size, uploadedAt,
				DocumentIngestionStatus.INDEXED, extracted.pageNumbersAvailable(), pageCount,
				extracted.text().length(), chunks.size(), extracted.truncated());
		StoredDocument document = new StoredDocument(metadata, extracted, chunks, stored);
		repository.save(document);
		retriever.index(documentId, chunks);
		return document;
	}

	public List<DocumentMetadata> list() {
		return repository.findAll().stream().map(StoredDocument::metadata).toList();
	}

	public StoredDocument get(String documentId) {
		return repository.findById(documentId).orElseThrow(() -> new DocumentNotFoundException(documentId));
	}

	public String preview(StoredDocument document) {
		return TextUtils.truncate(document.content().text(), PREVIEW_CHARS);
	}

	public void delete(String documentId) {
		StoredDocument removed = repository.delete(documentId)
			.orElseThrow(() -> new DocumentNotFoundException(documentId));
		retriever.remove(documentId);
		storage.delete(removed.storedFile());
		log.info("Deleted document {} '{}'", documentId, removed.metadata().filename());
	}

	/** Metadata and the index live in memory, so files stored by earlier runs are re-ingested at startup. */
	@EventListener(ApplicationReadyEvent.class)
	public void reindexStoredDocuments() {
		if (!storageProperties.reindexOnStartup()) {
			return;
		}
		int indexed = 0;
		for (DocumentStorage.StoredFile file : storage.listStoredFiles()) {
			if (repository.findById(file.documentId()).isPresent()) {
				continue;
			}
			try {
				byte[] content = Files.readAllBytes(file.path());
				Optional<SupportedDocumentFormat> format = SupportedDocumentFormat.fromFilename(file.filename());
				if (format.isEmpty()) {
					continue;
				}
				Instant uploadedAt = Files.getLastModifiedTime(file.path()).toInstant();
				process(file.documentId(), file.filename(), format.get(), content.length, uploadedAt, file.path(),
						content);
				indexed++;
			}
			catch (IOException | UncheckedIOException | DocuMindException ex) {
				log.warn("Skipping stored file {} during re-indexing: {}", file.path().getFileName(), ex.getMessage());
			}
		}
		if (indexed > 0) {
			log.info("Re-indexed {} stored document(s) from {}", indexed, storageProperties.directory());
		}
	}

}
