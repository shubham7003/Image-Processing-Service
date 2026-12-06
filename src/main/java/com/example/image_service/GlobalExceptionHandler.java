package com.example.image_service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Translates application and framework exceptions into consistent JSON error payloads.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

	public record ErrorResponse(
			int status,
			String error,
			String message,
			Instant timestamp,
			Map<String, String> details) {
	}

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ErrorResponse> handleResponseStatus(ResponseStatusException ex) {
		HttpStatusCode statusCode = ex.getStatusCode();
		HttpStatus resolved = HttpStatus.resolve(statusCode.value());
		String reasonPhrase = resolved != null ? resolved.getReasonPhrase() : statusCode.toString();
		String message = ex.getReason() != null ? ex.getReason() : reasonPhrase;
		return build(statusCode, reasonPhrase, message, null);
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
		Map<String, String> fieldErrors = new LinkedHashMap<>();
		for (FieldError err : ex.getBindingResult().getFieldErrors()) {
			fieldErrors.putIfAbsent(err.getField(), err.getDefaultMessage());
		}
		return build(HttpStatus.BAD_REQUEST, "Bad Request", "Validation failed", fieldErrors);
	}

	@ExceptionHandler({
			IllegalArgumentException.class,
			HttpMessageNotReadableException.class,
			MissingServletRequestPartException.class
	})
	public ResponseEntity<ErrorResponse> handleBadRequest(Exception ex) {
		return build(HttpStatus.BAD_REQUEST, "Bad Request", ex.getMessage(), null);
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	public ResponseEntity<ErrorResponse> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
		return build(HttpStatusCode.valueOf(413), "Payload Too Large", "Uploaded file exceeds maximum allowed size", null);
	}

	@ExceptionHandler(AccessDeniedException.class)
	public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex) {
		return build(HttpStatus.FORBIDDEN, "Forbidden", ex.getMessage(), null);
	}

	@ExceptionHandler(NoSuchElementException.class)
	public ResponseEntity<ErrorResponse> handleNotFound(NoSuchElementException ex) {
		return build(HttpStatus.NOT_FOUND, "Not Found", ex.getMessage(), null);
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex) {
		return build(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error", "An unexpected error occurred", null);
	}

	private ResponseEntity<ErrorResponse> build(
			HttpStatusCode status,
			String error,
			String message,
			Map<String, String> details) {
		ErrorResponse body = new ErrorResponse(status.value(), error, message, Instant.now(), details);
		return ResponseEntity.status(status).body(body);
	}
}
