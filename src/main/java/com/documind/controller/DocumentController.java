package com.documind.controller;

import java.util.List;

import com.documind.model.document.DocumentMetadata;
import com.documind.model.document.StoredDocument;
import com.documind.model.response.DocumentDetailsResponse;
import com.documind.model.response.DocumentUploadResponse;
import com.documind.service.DocumentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/documents")
@Tag(name = "Documents", description = "Upload and manage the documents that investigations search")
public class DocumentController {

	private final DocumentService documentService;

	public DocumentController(DocumentService documentService) {
		this.documentService = documentService;
	}

	@Operation(summary = "Upload a PDF, DOCX or TXT document",
			description = "The document is stored, its text extracted, chunked and indexed synchronously.")
	@PostMapping(path = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ResponseEntity<DocumentUploadResponse> upload(@RequestPart("file") MultipartFile file) {
		DocumentMetadata metadata = documentService.upload(file);
		return ResponseEntity.status(HttpStatus.CREATED).body(DocumentUploadResponse.from(metadata));
	}

	@Operation(summary = "List uploaded documents")
	@GetMapping
	public List<DocumentMetadata> list() {
		return documentService.list();
	}

	@Operation(summary = "Get document metadata, ingestion status and a content preview")
	@GetMapping("/{documentId}")
	public DocumentDetailsResponse get(@PathVariable String documentId) {
		StoredDocument document = documentService.get(documentId);
		return new DocumentDetailsResponse(document.metadata(), documentService.preview(document));
	}

	@Operation(summary = "Delete a document and remove it from the search index")
	@DeleteMapping("/{documentId}")
	public ResponseEntity<Void> delete(@PathVariable String documentId) {
		documentService.delete(documentId);
		return ResponseEntity.noContent().build();
	}

}
