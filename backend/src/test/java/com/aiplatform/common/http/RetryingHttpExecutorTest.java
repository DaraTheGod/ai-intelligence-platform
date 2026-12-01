package com.aiplatform.common.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/**
 * Retry behaviour against a fake HTTP server (WireMock, in-process, no network, no Docker).
 * Waits are recorded instead of slept, and randomness is fixed, so the test is fast and exact.
 */
class RetryingHttpExecutorTest {

	private WireMockServer server;
	private RestClient client;
	private final List<Duration> waits = new ArrayList<>();
	private RetryingHttpExecutor executor;

	private final HttpProperties props = new HttpProperties(Duration.ofSeconds(2), Duration.ofMillis(500),
			"test-agent", 3, Duration.ofSeconds(1), 0.2, Duration.ofSeconds(60));

	@BeforeEach
	void setUp() {
		server = new WireMockServer(options().dynamicPort().bindAddress("127.0.0.1"));
		server.start();
		HttpClientConfig.ExternalRestClientFactory factory = new HttpClientConfig().externalRestClientFactory(props);
		client = factory.create(server.baseUrl());
		Clock clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC);
		// random = 0.5 → jitter factor exactly 1.0, so backoff is exactly 1s, 2s, 4s
		executor = new RetryingHttpExecutor(props, clock, waits::add, () -> 0.5);
	}

	@AfterEach
	void tearDown() {
		server.stop();
	}

	private String call() {
		return executor.execute("test GET /x", () -> client.get().uri("/x").retrieve().body(String.class));
	}

	@Test
	void successOnFirstTryDoesNotWait() {
		server.stubFor(get(urlEqualTo("/x")).willReturn(aResponse().withStatus(200).withBody("ok")));
		assertThat(call()).isEqualTo("ok");
		assertThat(waits).isEmpty();
	}

	@Test
	void serverErrorsAreRetriedWithExponentialBackoff() {
		server.stubFor(get(urlEqualTo("/x")).inScenario("s").whenScenarioStateIs(Scenario.STARTED)
			.willReturn(aResponse().withStatus(503)).willSetStateTo("2"));
		server.stubFor(get(urlEqualTo("/x")).inScenario("s").whenScenarioStateIs("2")
			.willReturn(aResponse().withStatus(500)).willSetStateTo("3"));
		server.stubFor(get(urlEqualTo("/x")).inScenario("s").whenScenarioStateIs("3")
			.willReturn(aResponse().withStatus(200).withBody("ok")));

		assertThat(call()).isEqualTo("ok");
		assertThat(waits).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2));
	}

	@Test
	void rateLimitWaitsAsLongAsTheServerAsks() {
		server.stubFor(get(urlEqualTo("/x")).inScenario("r").whenScenarioStateIs(Scenario.STARTED)
			.willReturn(aResponse().withStatus(429).withHeader("Retry-After", "7")).willSetStateTo("ok"));
		server.stubFor(get(urlEqualTo("/x")).inScenario("r").whenScenarioStateIs("ok")
			.willReturn(aResponse().withStatus(200).withBody("ok")));

		assertThat(call()).isEqualTo("ok");
		assertThat(waits).containsExactly(Duration.ofSeconds(7));
	}

	@Test
	void rateLimitLongerThanTheLimitGivesUpImmediately() {
		server.stubFor(get(urlEqualTo("/x")).willReturn(aResponse().withStatus(429).withHeader("Retry-After", "3600")));

		assertThatThrownBy(this::call).isInstanceOfSatisfying(ExternalCallException.class, e -> {
			assertThat(e.errorCode()).isEqualTo("HTTP_RATE_LIMITED");
			assertThat(e.httpStatus()).isEqualTo(429);
		});
		assertThat(waits).isEmpty();
		server.verify(1, getRequestedFor(urlEqualTo("/x")));
	}

	@Test
	void notFoundIsNotRetried() {
		server.stubFor(get(urlEqualTo("/x")).willReturn(aResponse().withStatus(404)));

		assertThatThrownBy(this::call).isInstanceOfSatisfying(ExternalCallException.class, e -> {
			assertThat(e.errorCode()).isEqualTo("HTTP_NOT_FOUND");
			assertThat(e.httpStatus()).isEqualTo(404);
		});
		server.verify(1, getRequestedFor(urlEqualTo("/x")));
	}

	@Test
	void persistentServerErrorStopsAfterMaxRetries() {
		server.stubFor(get(urlEqualTo("/x")).willReturn(aResponse().withStatus(502)));

		assertThatThrownBy(this::call).isInstanceOfSatisfying(ExternalCallException.class,
				e -> assertThat(e.errorCode()).isEqualTo("HTTP_SERVER_ERROR"));
		server.verify(4, getRequestedFor(urlEqualTo("/x")));   // 1 try + 3 retries
		assertThat(waits).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4));
	}

	@Test
	void timeoutsAreRetriedThenReportedAsNetworkError() {
		// Read timeout is 500 ms; the fake server answers after 1.5 s.
		server.stubFor(get(urlEqualTo("/x")).willReturn(aResponse().withStatus(200).withFixedDelay(1500)));

		assertThatThrownBy(this::call).isInstanceOfSatisfying(ExternalCallException.class, e -> {
			assertThat(e.errorCode()).isEqualTo("NETWORK_ERROR");
			assertThat(e.httpStatus()).isNull();
		});
		server.verify(4, getRequestedFor(urlEqualTo("/x")));
	}

	@Test
	void malformedJsonIsNotRetried() {
		server.stubFor(get(urlEqualTo("/x")).willReturn(aResponse().withStatus(200)
			.withHeader("Content-Type", "application/json").withBody("{not json")));

		assertThatThrownBy(() -> executor.execute("test", () -> client.get().uri("/x").retrieve().body(Map.class)))
			.isInstanceOfSatisfying(ExternalCallException.class, e -> assertThat(e.errorCode()).isEqualTo("MALFORMED_RESPONSE"));
		server.verify(1, getRequestedFor(urlEqualTo("/x")));
	}

	@Test
	void sendsTheGenericUserAgent() {
		server.stubFor(get(urlEqualTo("/x")).willReturn(aResponse().withStatus(200).withBody("ok")));
		call();
		server.verify(getRequestedFor(urlEqualTo("/x"))
			.withHeader("User-Agent", com.github.tomakehurst.wiremock.client.WireMock.equalTo("test-agent")));
	}

	@Test
	void jitterStaysWithinTwentyPercent() {
		RetryingHttpExecutor low = new RetryingHttpExecutor(props, Clock.systemUTC(), d -> { }, () -> 0.0);
		RetryingHttpExecutor high = new RetryingHttpExecutor(props, Clock.systemUTC(), d -> { }, () -> 1.0);
		assertThat(low.backoff(0)).isEqualTo(Duration.ofMillis(800));
		assertThat(high.backoff(0)).isEqualTo(Duration.ofMillis(1200));
		assertThat(high.backoff(2)).isEqualTo(Duration.ofMillis(4800));
	}
}
