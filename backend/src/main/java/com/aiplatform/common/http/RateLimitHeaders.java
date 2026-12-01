package com.aiplatform.common.http;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.HttpHeaders;

/**
 * Reads "please wait" information from response headers. Formats seen in the sources' documentation
 * and real responses (2026-12-01):
 * <ul>
 *   <li>{@code Retry-After: 30} (seconds) or an HTTP date (standard HTTP)</li>
 *   <li>{@code X-RateLimit-Reset: <timestamp>} (OpenRouter): epoch milliseconds or seconds</li>
 *   <li>{@code RateLimit: "api";r=499;t=226} (Hugging Face): r = requests remaining, t = seconds until reset</li>
 * </ul>
 */
public final class RateLimitHeaders {

	private static final Pattern HF_REMAINING = Pattern.compile("(?:^|;)\\s*r=(\\d+)");
	private static final Pattern HF_RESET = Pattern.compile("(?:^|;)\\s*t=(\\d+)");

	private RateLimitHeaders() {
	}

	/** How long the server asks us to wait, if it says so. Never negative. */
	public static Optional<Duration> requestedWait(HttpHeaders headers, Clock clock) {
		if (headers == null) {
			return Optional.empty();
		}
		return retryAfter(headers.getFirst(HttpHeaders.RETRY_AFTER), clock)
			.or(() -> rateLimitReset(headers.getFirst("X-RateLimit-Reset"), clock))
			.or(() -> huggingFaceReset(headers.getFirst("RateLimit")));
	}

	/** Hugging Face: requests remaining in the current window ({@code r=}). */
	public static OptionalInt huggingFaceRemaining(HttpHeaders headers) {
		String value = headers == null ? null : headers.getFirst("RateLimit");
		if (value == null) {
			return OptionalInt.empty();
		}
		Matcher m = HF_REMAINING.matcher(value);
		return m.find() ? OptionalInt.of(Integer.parseInt(m.group(1))) : OptionalInt.empty();
	}

	/** Hugging Face: seconds until the window resets ({@code t=}). */
	public static Optional<Duration> huggingFaceReset(String value) {
		if (value == null) {
			return Optional.empty();
		}
		Matcher m = HF_RESET.matcher(value);
		return m.find() ? Optional.of(Duration.ofSeconds(Long.parseLong(m.group(1)))) : Optional.empty();
	}

	static Optional<Duration> retryAfter(String value, Clock clock) {
		if (value == null || value.isBlank()) {
			return Optional.empty();
		}
		String v = value.trim();
		if (v.chars().allMatch(Character::isDigit)) {
			return Optional.of(Duration.ofSeconds(Long.parseLong(v)));
		}
		try {
			Instant at = ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
			return Optional.of(nonNegative(Duration.between(clock.instant(), at)));
		}
		catch (DateTimeParseException e) {
			return Optional.empty();
		}
	}

	static Optional<Duration> rateLimitReset(String value, Clock clock) {
		if (value == null || value.isBlank() || !value.trim().chars().allMatch(Character::isDigit)) {
			return Optional.empty();
		}
		long n = Long.parseLong(value.trim());
		Instant now = clock.instant();
		if (n > 1_000_000_000_000L) {          // epoch milliseconds
			return Optional.of(nonNegative(Duration.between(now, Instant.ofEpochMilli(n))));
		}
		if (n > 1_000_000_000L) {              // epoch seconds
			return Optional.of(nonNegative(Duration.between(now, Instant.ofEpochSecond(n))));
		}
		return Optional.of(Duration.ofSeconds(n));   // small number: seconds from now
	}

	private static Duration nonNegative(Duration d) {
		return d.isNegative() ? Duration.ZERO : d;
	}
}
