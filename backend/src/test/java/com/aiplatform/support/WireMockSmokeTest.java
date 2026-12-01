package com.aiplatform.support;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/**
 * Slice-1 compatibility check: WireMock (fake external APIs, in-process, no Docker) works together
 * with Spring Boot 4.1's RestClient. Later slices use WireMock to simulate OpenRouter / Hugging Face.
 */
class WireMockSmokeTest {

	private WireMockServer server;

	@BeforeEach
	void start() {
		server = new WireMockServer(options().dynamicPort().bindAddress("127.0.0.1"));
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop();
	}

	@Test
	void restClientTalksToWireMock() {
		server.stubFor(get(urlEqualTo("/api/v1/ping"))
			.willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody("{\"ok\":true}")));

		String body = RestClient.create(server.baseUrl()).get().uri("/api/v1/ping").retrieve().body(String.class);

		assertThat(body).isEqualTo("{\"ok\":true}");
	}
}
