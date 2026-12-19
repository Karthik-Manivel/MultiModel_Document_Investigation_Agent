package com.documind.controller;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import com.documind.config.StorageProperties;
import com.documind.exception.DocuMindException;
import com.documind.exception.ErrorCode;
import com.documind.exception.InvestigationFailedException;
import com.documind.model.response.ErrorResponse;
import com.documind.trace.CorrelationIdFilter;
import com.documind.util.SecretRedactor;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Maps every error to the same {@link ErrorResponse} shape; never leaks stack traces or secrets. */
@RestControllerAdvice
public class GlobalExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	private final SecretRedactor redactor;

	private final StorageProperties storageProperties;

	private final Clock clock;

	public GlobalExceptionHandler(SecretRedactor redactor, StorageProperties storageProperties, Clock clock) {
		this.redactor = redactor;
		this.storageProperties = storageProperties;
		this.clock = clock;
	}

	@ExceptionHandler(InvestigationFailedException.class)
	ResponseEntity<ErrorResponse> investigationFailed(InvestigationFailedException ex, HttpServletRequest request) {
		var investigation = ex.investigation();
		var failure = investigation.failure();
		return build(ex.errorCode().httpStatus(), ex.errorCode().name(), ex.getMessage(), request,
				investigation.investigationId(), failure == null ? null : failure.failedAgent(),
				List.of("Execution trace: /api/investigations/" + investigation.investigationId() + "/trace"));
	}

	@ExceptionHandler(DocuMindException.class)
	ResponseEntity<ErrorResponse> documind(DocuMindException ex, HttpServletRequest request) {
		if (ex.errorCode() == ErrorCode.INTERNAL_ERROR) {
			log.error("Internal error", ex);
		}
		return build(ex.errorCode().httpStatus(), ex.errorCode().name(), ex.getMessage(), request, null, null,
				ex.details());
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ErrorResponse> invalidBody(MethodArgumentNotValidException ex, HttpServletRequest request) {
		List<String> details = ex.getBindingResult()
			.getFieldErrors()
			.stream()
			.map((FieldError e) -> e.getField() + ": " + e.getDefaultMessage())
			.sorted()
			.toList();
		return build(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST.name(), "Request validation failed", request,
				null, null, details);
	}

	@ExceptionHandler(HandlerMethodValidationException.class)
	ResponseEntity<ErrorResponse> invalidParameters(HandlerMethodValidationException ex, HttpServletRequest request) {
		List<String> details = ex.getAllErrors().stream().map(e -> String.valueOf(e.getDefaultMessage())).toList();
		return build(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST.name(), "Request validation failed", request,
				null, null, details);
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ErrorResponse> unreadable(HttpMessageNotReadableException ex, HttpServletRequest request) {
		return build(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST.name(),
				"Malformed JSON request body or invalid field type", request, null, null, List.of());
	}

	@ExceptionHandler(MissingServletRequestPartException.class)
	ResponseEntity<ErrorResponse> missingPart(MissingServletRequestPartException ex, HttpServletRequest request) {
		return build(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST.name(),
				"Missing multipart field '" + ex.getRequestPartName() + "'", request, null, null, List.of());
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	ResponseEntity<ErrorResponse> tooLarge(MaxUploadSizeExceededException ex, HttpServletRequest request) {
		return build(HttpStatus.PAYLOAD_TOO_LARGE, ErrorCode.FILE_TOO_LARGE.name(),
				"Uploaded file exceeds the configured limit of " + storageProperties.maxFileSize(), request, null,
				null, List.of());
	}

	@ExceptionHandler(MultipartException.class)
	ResponseEntity<ErrorResponse> multipart(MultipartException ex, HttpServletRequest request) {
		return build(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST.name(),
				"Invalid multipart request: send the document as multipart/form-data field 'file'", request, null,
				null, List.of());
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	ResponseEntity<ErrorResponse> mediaType(HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
		return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorCode.INVALID_REQUEST.name(),
				"Unsupported request content type: " + ex.getContentType(), request, null, null, List.of());
	}

	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	ResponseEntity<ErrorResponse> method(HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
		return build(HttpStatus.METHOD_NOT_ALLOWED, ErrorCode.INVALID_REQUEST.name(), ex.getMessage(), request, null,
				null, List.of());
	}

	@ExceptionHandler(NoResourceFoundException.class)
	ResponseEntity<ErrorResponse> noResource(NoResourceFoundException ex, HttpServletRequest request) {
		return build(HttpStatus.NOT_FOUND, "NOT_FOUND", "No endpoint " + request.getMethod() + " "
				+ request.getRequestURI(), request, null, null, List.of());
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ErrorResponse> unexpected(Exception ex, HttpServletRequest request) {
		log.error("Unexpected error handling {} {}", request.getMethod(), request.getRequestURI(), ex);
		return build(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR.name(),
				"An unexpected error occurred. Use the correlation ID to find details in the server logs.", request,
				null, null, List.of());
	}

	private ResponseEntity<ErrorResponse> build(HttpStatus status, String code, String message,
			HttpServletRequest request, String investigationId, String failedAgent, List<String> details) {
		ErrorResponse body = new ErrorResponse(Instant.now(clock), status.value(), status.getReasonPhrase(), code,
				redactor.redact(message), request.getRequestURI(), MDC.get(CorrelationIdFilter.MDC_KEY),
				investigationId, failedAgent,
				details == null || details.isEmpty() ? null : details.stream().map(redactor::redact).toList());
		return ResponseEntity.status(status).body(body);
	}

}
