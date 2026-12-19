package com.documind.model.agent;

public enum AgentName {

	INVESTIGATION_PLANNER("Investigation Planner"),
	EVIDENCE_RESEARCHER("Evidence Researcher"),
	EVIDENCE_ANALYST("Evidence Analyst"),
	REPORT_GENERATOR("Report Generator");

	private final String displayName;

	AgentName(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return displayName;
	}

}
