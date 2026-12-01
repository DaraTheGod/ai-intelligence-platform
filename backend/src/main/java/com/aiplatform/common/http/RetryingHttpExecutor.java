package com.aiplatform.common.http;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Runs one external HTTP call with bounded retries (CLAUDE.md: retries, rate limits, timeouts).
 * <ul>
 *   <li>429 Too Many Requests: waits as long as the server asks (Retry-After / X-RateLimit-Reset /
 *       Hugging Face RateLimit). If it asks for longer than {@code maxRetryWait}, gives up rather than hammering.</li>
 *   <li>5xx server errors and network errors/timeouts: exponential backoff with jitter (1s, 2s, 4s ±20%).</li>
 *   <li>Other 4xx (e.g. 404): no retry. Retrying would not help.</li>
 *   <li>Unreadable/malformed response: no retry.</li>
 * </ul>
 * All failures become {@link ExternalCallException} with safe details only.
 */
public class RetryingHttpExecutor {

	/** Abstraction over Thread.sleep so tests can record waits instead of actually waiting. */
	@FunctionalInterface
	public interface Sleeper {
		void sleep(Duration duration) throws InterruptedException;
	}

	private static final Logger log = LoggerFactory.getLogger(RetryingHttpExecutor.class);

	private final HttpProperties props;
	private final Clock clock;
	private final Sleeper sleeper;
	private final DoubleSupplier random;

	public RetryingHttpExecutor(HttpProperties props, Clock clock) {
		this(props, clock, d -> Thread.sleep(d.toMillis()), () -> ThreadLocalRandom.current().nextDouble());
	}

	public RetryingHttpExecutor(HttpProperties props, Clock clock, Sleeper sleeper, DoubleSupplier random) {
		this.props = props;
		this.clock = clock;
		this.sleeper = sleeper;
		this.random = random;
	}

	/**
	 * @param operation short description for logs/errors, e.g. "openrouter GET /models" (no secrets)
	 * @param call      the actual HTTP call
	 */
	public <T> T execute(String operation, Supplier<T> call) {
		for (int attempt = 0; ; attempt++) {
			boolean last = attempt >= props.maxRetries();
			Duration wait;
			try {
				return call.get();
			}
			catch (RestClientResponseException e) {
				int status = e.getStatusCode().value();
				boolean retryable = status == 429 || status >= 500;
				if (!retryable || last) {
					throw fromStatus(operation, status, e, attempt + 1);
				}
				Optional<Duration> requested = RateLimitHeaders.requestedWait(e.getResponseHeaders(), clock);
				if (requested.isPresent() && requested.get().compareTo(props.maxRetryWait()) > 0) {
					throw new ExternalCallException("HTTP_RATE_LIMITED", status,
							operation + ": server asked to wait " + requested.get().toSeconds()
									+ "s (longer than the " + props.maxRetryWait().toSeconds() + "s limit)", e);
				}
				final int attemptNo = attempt;
				wait = requested.orElseGet(() -> backoff(attemptNo));
				log.info("{} returned HTTP {}; retry {}/{} in {} ms", operation, status, attempt + 1, props.maxRetries(), wait.toMillis());
			}
			catch (ResourceAccessException e) {   // connect/read timeouts and other I/O errors
				if (last) {
					throw new ExternalCallException("NETWORK_ERROR", null,
							operation + ": network error or timeout after " + (attempt + 1) + " attempt(s)", e);
				}
				wait = backoff(attempt);
				log.info("{} network error/timeout; retry {}/{} in {} ms", operation, attempt + 1, props.maxRetries(), wait.toMillis());
			}
			catch (RestClientException e) {       // e.g. body could not be parsed as JSON
				throw new ExternalCallException("MALFORMED_RESPONSE", null, operation + ": response could not be read", e);
			}
			pause(operation, wait);
		}
	}

	/** Exponential backoff: initial * 2^attempt, multiplied by a random factor in [1 - jitter, 1 + jitter]. */
	Duration backoff(int attempt) {
		double base = props.initialBackoff().toMillis() * Math.pow(2, attempt);
		double factor = 1 + props.jitter() * (2 * random.getAsDouble() - 1);
		return Duration.ofMillis(Math.round(base * factor));
	}

	private void pause(String operation, Duration wait) {
		try {
			sleeper.sleep(wait);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new ExternalCallException("INTERRUPTED", null, operation + ": interrupted while waiting to retry", e);
		}
	}

	private static ExternalCallException fromStatus(String operation, int status, Throwable cause, int attempts) {
		String code = switch (status) {
			case 404 -> "HTTP_NOT_FOUND";
			case 429 -> "HTTP_RATE_LIMITED";
			default -> status >= 500 ? "HTTP_SERVER_ERROR" : "HTTP_CLIENT_ERROR";
		};
		return new ExternalCallException(code, status,
				operation + ": HTTP " + status + " after " + attempts + " attempt(s)", cause);
	}
}
