package com.documind.model.evidence;

public record EvidenceConflict(String conflictId, String subQuestionId, String description, ConflictSide sideA,
		ConflictSide sideB, String uncertaintyNote) {
}
