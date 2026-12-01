package com.aiplatform.common.api;

import java.util.List;

import com.aiplatform.identity.ModelMergeService.CandidateNotPendingException;
import com.aiplatform.sources.SyncExceptions;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * One error shape for the whole API: {@code {code, message, requestId}} (API_DESIGN.md).
 * Messages are safe: no stack traces, SQL, headers or secrets are ever returned.
 */
@RestControllerAdvice
public class ApiErrors {

	/** The error body. {@code requestId} matches the X-Request-Id header and the server log. */
	public record ApiError(String code, String message, String requestId) {
	}

	/** A resource that does not exist (404). */
	public static class NotFoundException extends RuntimeException {
		public NotFoundException(String what) {
			super(what + " not found");
		}
	}

	/** A request parameter outside its allowed range or list (400). */
	public static class BadRequestException extends RuntimeException {
		public BadRequestException(String message) {
			super(message);
		}
	}

	private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

	@ExceptionHandler(NotFoundException.class)
	ResponseEntity<ApiError> notFound(NotFoundException e) {
		return error(HttpStatus.NOT_FOUND, "NOT_FOUND", e.getMessage());
	}

	@ExceptionHandler(NoResourceFoundException.class)
	ResponseEntity<ApiError> noRoute(NoResourceFoundException e) {
		return error(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such API route");
	}

	@ExceptionHandler({ BadRequestException.class, MissingServletRequestParameterException.class })
	ResponseEntity<ApiError> badRequest(Exception e) {
		return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", e.getMessage());
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	ResponseEntity<ApiError> typeMismatch(MethodArgumentTypeMismatchException e) {
		return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Invalid value for parameter '" + e.getName() + "'");
	}

	@ExceptionHandler(HandlerMethodValidationException.class)
	ResponseEntity<ApiError> validation(HandlerMethodValidationException e) {
		List<String> problems = e.getAllErrors().stream().map(err -> err.getDefaultMessage()).toList();
		return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", String.join("; ", problems));
	}

	@ExceptionHandler({ SyncExceptions.UnknownSourceException.class, SyncExceptions.UnknownSyncJobException.class })
	ResponseEntity<ApiError> unknownJob(RuntimeException e) {
		return error(HttpStatus.NOT_FOUND, "NOT_FOUND", e.getMessage());
	}

	@ExceptionHandler(SyncExceptions.SyncAlreadyRunningException.class)
	ResponseEntity<ApiError> running(RuntimeException e) {
		return error(HttpStatus.CONFLICT, "SYNC_ALREADY_RUNNING", e.getMessage());
	}

	@ExceptionHandler(SyncExceptions.SyncNotAllowedException.class)
	ResponseEntity<ApiError> notAllowed(RuntimeException e) {
		return error(HttpStatus.CONFLICT, "SYNC_NOT_ALLOWED", e.getMessage());
	}

	@ExceptionHandler(CandidateNotPendingException.class)
	ResponseEntity<ApiError> decided(RuntimeException e) {
		return error(HttpStatus.CONFLICT, "CANDIDATE_ALREADY_DECIDED", e.getMessage());
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ApiError> unexpected(Exception e, HttpServletRequest request) {
		log.error("Unexpected error on {} {}", request.getMethod(), request.getRequestURI(), e);
		return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Unexpected error; see the server log for this request ID");
	}

	private static ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).body(new ApiError(code, message, MDC.get(RequestIdFilter.MDC_KEY)));
	}
}
