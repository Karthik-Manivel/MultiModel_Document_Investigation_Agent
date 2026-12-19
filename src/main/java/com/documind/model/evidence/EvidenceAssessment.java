package com.documind.model.evidence;

public enum EvidenceAssessment {

	SUFFICIENT, PARTIALLY_SUFFICIENT, INSUFFICIENT;

	/** Returns the weaker (less sufficient) of the two assessments. */
	public EvidenceAssessment atMost(EvidenceAssessment cap) {
		return this.ordinal() >= cap.ordinal() ? this : cap;
	}

}
