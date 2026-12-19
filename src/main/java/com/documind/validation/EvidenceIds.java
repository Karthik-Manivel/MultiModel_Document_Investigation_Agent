package com.documind.validation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/** Normalizes evidence references produced by an LLM ("e3", "[E3]", " E3 ") to the canonical form "E3". */
final class EvidenceIds {

	private EvidenceIds() {
	}

	static String normalize(String raw) {
		if (raw == null) {
			return "";
		}
		return raw.replaceAll("[\\[\\]\\s]", "").toUpperCase(Locale.ROOT);
	}

	/** Returns the known IDs (deduplicated, in order) and collects the unknown ones into {@code unknown}. */
	static List<String> partition(Collection<String> raw, Predicate<String> known, Collection<String> unknown) {
		Set<String> valid = new LinkedHashSet<>();
		if (raw != null) {
			for (String id : raw) {
				String normalized = normalize(id);
				if (normalized.isEmpty()) {
					continue;
				}
				if (known.test(normalized)) {
					valid.add(normalized);
				}
				else {
					unknown.add(id);
				}
			}
		}
		return new ArrayList<>(valid);
	}

}
