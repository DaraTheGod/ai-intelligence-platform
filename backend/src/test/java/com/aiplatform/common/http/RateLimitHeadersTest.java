package com.aiplatform.common.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

class RateLimitHeadersTest {

	private final Instant now = Instant.parse("2026-12-01T10:00:00Z");
	private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);

	private HttpHeaders headers(String name, String value) {
		HttpHeaders h = new HttpHeaders();
		h.add(name, value);
		return h;
	}

	@Test
	void retryAfterSeconds() {
		assertThat(RateLimitHeaders.requestedWait(headers("Retry-After", "30"), clock)).contains(Duration.ofSeconds(30));
	}

	@Test
	void retryAfterHttpDate() {
		assertThat(RateLimitHeaders.requestedWait(headers("Retry-After", "Tue, 1 Dec 2026 10:00:45 GMT"), clock))
			.contains(Duration.ofSeconds(45));
	}

	@Test
	void openRouterResetAsEpochMillisAndSeconds() {
		String millis = String.valueOf(now.plusSeconds(12).toEpochMilli());
		assertThat(RateLimitHeaders.requestedWait(headers("X-RateLimit-Reset", millis), clock)).contains(Duration.ofSeconds(12));
		String seconds = String.valueOf(now.plusSeconds(7).getEpochSecond());
		assertThat(RateLimitHeaders.requestedWait(headers("X-RateLimit-Reset", seconds), clock)).contains(Duration.ofSeconds(7));
	}

	@Test
	void resetInThePastMeansNoWait() {
		String past = String.valueOf(now.minusSeconds(5).toEpochMilli());
		assertThat(RateLimitHeaders.requestedWait(headers("X-RateLimit-Reset", past), clock)).contains(Duration.ZERO);
	}

	@Test
	void huggingFaceFormatFromARealResponse() {
		// Exact header value observed from huggingface.co on 2026-12-01.
		HttpHeaders h = headers("RateLimit", "\"api\";r=499;t=226");
		assertThat(RateLimitHeaders.huggingFaceRemaining(h)).hasValue(499);
		assertThat(RateLimitHeaders.requestedWait(h, clock)).contains(Duration.ofSeconds(226));
	}

	@Test
	void missingOrGarbageHeadersMeanNoInformation() {
		assertThat(RateLimitHeaders.requestedWait(new HttpHeaders(), clock)).isEmpty();
		assertThat(RateLimitHeaders.requestedWait(headers("Retry-After", "soon"), clock)).isEmpty();
		assertThat(RateLimitHeaders.requestedWait(null, clock)).isEmpty();
	}
}
