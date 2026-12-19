package com.documind.exception;

public class InvalidRequestException extends DocuMindException {

	public InvalidRequestException(String message) {
		super(ErrorCode.INVALID_REQUEST, message);
	}

}
