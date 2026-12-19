package com.documind.model.document;

import java.nio.file.Path;
import java.util.List;

public record StoredDocument(DocumentMetadata metadata, ExtractedDocument content, List<DocumentChunk> chunks,
		Path storedFile) {

	public StoredDocument {
		chunks = List.copyOf(chunks);
	}

}
