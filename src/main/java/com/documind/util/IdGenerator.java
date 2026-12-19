package com.documind.util;

import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class IdGenerator {

	public String newDocumentId() {
		return "doc-" + shortId();
	}

	public String newInvestigationId() {
		return "inv-" + shortId();
	}

	private static String shortId() {
		return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
	}

}
