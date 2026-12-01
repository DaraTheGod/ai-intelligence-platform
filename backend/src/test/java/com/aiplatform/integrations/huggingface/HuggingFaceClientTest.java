package com.aiplatform.integrations.huggingface;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.aiplatform.common.http.ExternalCallException;
import com.aiplatform.common.http.HttpClientConfig;
import com.aiplatform.common.http.HttpProperties;
import com.aiplatform.common.http.RetryingHttpExecutor;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Hugging Face client against a fake Hub (WireMock): cursor pagination, link safety, rate-limit pauses, token use. */
class HuggingFaceClientTest {

	private WireMockServer server;
	private final List<Duration> pauses = new ArrayList<>();

	private final HttpProperties http = new HttpProperties(Duration.ofSeconds(2), Duration.ofSeconds(5), "test-agent", 0,
			Duration.ofMillis(1), 0.0, Duration.ofSeconds(60));

	@BeforeEach
	void start() {
		server = new WireMockServer(options().dynamicPort().bindAddress("127.0.0.1"));
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop();
	}

	private HuggingFaceClient client(String token) {
		HuggingFaceProperties props = new HuggingFaceProperties(server.baseUrl() + "/api", token, 2, 5, 20,
				Duration.ofSeconds(300), List.of("Qwen"), List.of("text-generation"), false, 5000, List.of(), true);
		HuggingFaceClient c = new HuggingFaceClient(new HttpClientConfig().externalRestClientFactory(http),
				new RetryingHttpExecutor(http, Clock.systemUTC()), props);
		c.setPauser(pauses::add);
		return c;
	}

	private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder list(String body) {
		return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
	}

	@Test
	void followsTheCursorInTheLinkHeaderAndRequestsOnlySelectedFields() {
		String page2 = server.baseUrl() + "/api/models?author=Qwen&cursor=abc";
		server.stubFor(get(urlPathEqualTo("/api/models")).withQueryParam("cursor", absent())
			.willReturn(list("[{\"id\":\"Qwen/a\"},{\"id\":\"Qwen/b\"}]").withHeader("Link", "<" + page2 + ">; rel=\"next\"")));
		server.stubFor(get(urlPathEqualTo("/api/models")).withQueryParam("cursor", equalTo("abc"))
			.willReturn(list("[{\"id\":\"Qwen/c\"}]")));

		List<JsonNode> repos = client(null).listModels("Qwen", "text-generation");

		assertThat(repos).extracting(r -> r.path("id").asString()).containsExactly("Qwen/a", "Qwen/b", "Qwen/c");
		server.verify(getRequestedFor(urlPathEqualTo("/api/models"))
			.withQueryParam("author", equalTo("Qwen"))
			.withQueryParam("pipeline_tag", equalTo("text-generation"))
			.withQueryParam("expand[]", equalTo("cardData"))
			.withQueryParam("expand[]", equalTo("safetensors"))
			.withHeader("Authorization", absent()));
	}

	@Test
	void refusesAPaginationLinkThatPointsToAnotherHost() {
		server.stubFor(get(urlPathEqualTo("/api/models"))
			.willReturn(list("[{\"id\":\"Qwen/a\"}]").withHeader("Link", "<https://evil.example/api/models?cursor=x>; rel=\"next\"")));

		assertThatThrownBy(() -> client(null).listModels("Qwen", "text-generation"))
			.isInstanceOfSatisfying(ExternalCallException.class, e -> assertThat(e.errorCode()).isEqualTo("UNEXPECTED_NEXT_LINK"));
	}

	@Test
	void pausesUntilTheRateLimitWindowResetsWhenFewRequestsRemain() {
		server.stubFor(get(urlPathEqualTo("/api/models"))
			.willReturn(list("[]").withHeader("RateLimit", "\"api\";r=3;t=42")));

		client(null).listModels("Qwen", "text-generation");

		assertThat(pauses).containsExactly(Duration.ofSeconds(42));
	}

	@Test
	void noPauseWhileEnoughRequestsRemain() {
		server.stubFor(get(urlPathEqualTo("/api/models"))
			.willReturn(list("[]").withHeader("RateLimit", "\"api\";r=499;t=226")));

		client(null).listModels("Qwen", "text-generation");

		assertThat(pauses).isEmpty();
	}

	@Test
	void sendsTheOptionalTokenOnlyWhenConfigured() {
		server.stubFor(get(urlPathEqualTo("/api/models")).willReturn(list("[]")));
		client("hf_test_token_not_real").listModels("Qwen", "text-generation");
		server.verify(getRequestedFor(urlPathEqualTo("/api/models")).withHeader("Authorization", equalTo("Bearer hf_test_token_not_real")));
	}

	@Test
	void singleRepoIdIsValidatedBeforeAnyRequest() {
		assertThatThrownBy(() -> client(null).getModel("../../etc"))
			.isInstanceOfSatisfying(ExternalCallException.class, e -> assertThat(e.errorCode()).isEqualTo("INVALID_REPO_ID"));
		assertThat(server.getAllServeEvents()).isEmpty();
	}

	@Test
	void tokenNeverAppearsInToString() {
		HuggingFaceProperties p = new HuggingFaceProperties("https://x/api", "hf_secret_value", 10, 1, 1,
				Duration.ofSeconds(1), List.of("a"), List.of("b"), false, 0, List.of(), false);
		assertThat(p.toString()).doesNotContain("hf_secret_value").contains("<set>");
	}
}
