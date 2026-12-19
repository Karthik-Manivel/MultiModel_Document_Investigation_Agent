package com.documind.model.evidence;

import java.util.List;

public record ConflictSide(String statement, List<String> evidenceIds) {

	public ConflictSide {
		evidenceIds = evidenceIds == null ? List.of() : List.copyOf(evidenceIds);
	}

}
