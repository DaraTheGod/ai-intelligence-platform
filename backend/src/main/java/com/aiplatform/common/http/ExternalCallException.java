package com.aiplatform.common.http;

/**
 * A failed call to an external API, reduced to safe information: a machine-readable code,
 * the HTTP status if there was one, and a short message. It never contains headers, tokens
 * or full response bodies, so it can be stored in sync_run_items and shown to the owner.
 */
public class ExternalCallException extends RuntimeException {

	private final String errorCode;
	private final Integer httpStatus;

	public ExternalCallException(String errorCode, Integer httpStatus, String safeMessage, Throwable cause) {
		super(safeMessage, cause);
		this.errorCode = errorCode;
		this.httpStatus = httpStatus;
	}

	/** e.g. HTTP_RATE_LIMITED, HTTP_SERVER_ERROR, HTTP_NOT_FOUND, HTTP_CLIENT_ERROR, NETWORK_ERROR, MALFORMED_RESPONSE */
	public String errorCode() {
		return errorCode;
	}

	/** HTTP status code, or null for network/parse errors. */
	public Integer httpStatus() {
		return httpStatus;
	}
}
