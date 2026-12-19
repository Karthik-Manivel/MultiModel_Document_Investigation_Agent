package com.documind.model.document;

/**
 * Text of a single page. {@code pageNumber} is {@code null} when the source format has no reliable page concept.
 */
public record PageContent(Integer pageNumber, String text) {
}
