package com.documind.model.investigation;

import com.documind.exception.ErrorCode;

public record InvestigationFailure(String failedAgent, ErrorCode errorCode, String message) {
}
