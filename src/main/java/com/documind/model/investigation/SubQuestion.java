package com.documind.model.investigation;

import java.util.List;

public record SubQuestion(String id, String question, String expectedInformation, List<String> keywords) {

	public SubQuestion {
		keywords = keywords == null ? List.of() : List.copyOf(keywords);
	}

}
