package com.documind.exception;

import com.documind.model.investigation.Investigation;
import com.documind.model.investigation.InvestigationFailure;
import java.util.List;

/** Thrown to the API layer when an investigation ends in FAILED; the snapshot (with trace) is already stored. */
public class InvestigationFailedException extends DocuMindException {

	private final Investigation investigation;

	public InvestigationFailedException(Investigation investigation) {
		super(failure(investigation).errorCode(), "Investigation " + investigation.investigationId()
				+ " failed: " + failure(investigation).message(), false, List.of(), null);
		this.investigation = investigation;
	}

	private static InvestigationFailure failure(Investigation investigation) {
		return investigation.failure() != null ? investigation.failure()
				: new InvestigationFailure(null, ErrorCode.INTERNAL_ERROR, "Unknown failure");
	}

	public Investigation investigation() {
		return investigation;
	}

}
