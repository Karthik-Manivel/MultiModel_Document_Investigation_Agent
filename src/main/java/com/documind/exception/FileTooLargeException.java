package com.documind.exception;

public class FileTooLargeException extends DocuMindException {

	public FileTooLargeException(String message) {
		super(ErrorCode.FILE_TOO_LARGE, message);
	}

}
