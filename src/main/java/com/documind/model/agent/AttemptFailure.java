package com.documind.model.agent;

import com.documind.exception.ErrorCode;

public record AttemptFailure(int attempt, ErrorCode errorCode, String message, boolean retryable, long durationMs) {
}
