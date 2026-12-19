package com.documind.exception;

public class InvestigationNotFoundException extends DocuMindException {

	public InvestigationNotFoundException(String id) {
		super(ErrorCode.INVESTIGATION_NOT_FOUND, "Investigation not found: " + id);
	}

}
