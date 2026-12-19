package com.documind.model.response;

import com.documind.model.document.DocumentMetadata;

public record DocumentDetailsResponse(DocumentMetadata metadata, String contentPreview) {
}
