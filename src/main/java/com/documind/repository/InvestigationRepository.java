package com.documind.repository;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.documind.config.InvestigationProperties;
import com.documind.model.investigation.Investigation;

import org.springframework.stereotype.Repository;

/**
 * Bounded in-memory investigation history; the oldest entries are evicted beyond {@code historyLimit}.
 */
@Repository
public class InvestigationRepository {

	private final Map<String, Investigation> investigations;

	public InvestigationRepository(InvestigationProperties properties) {
		int limit = properties.historyLimit();
		this.investigations = new LinkedHashMap<>(16, 0.75f, false) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<String, Investigation> eldest) {
				return size() > limit;
			}
		};
	}

	public synchronized void save(Investigation investigation) {
		investigations.put(investigation.investigationId(), investigation);
	}

	public synchronized Optional<Investigation> findById(String investigationId) {
		return Optional.ofNullable(investigations.get(investigationId));
	}

	/** Most recent first. */
	public synchronized List<Investigation> findAll() {
		List<Investigation> all = new ArrayList<>(investigations.values());
		all.sort(Comparator.comparing(Investigation::startedAt).reversed());
		return all;
	}

}
