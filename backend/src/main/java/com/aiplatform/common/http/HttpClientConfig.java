package com.aiplatform.common.http;

import java.net.http.HttpClient;
import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Shared building blocks for calling external APIs: a factory for RestClients with our timeouts and
 * generic User-Agent, and the retrying executor. Each source adapter (OpenRouter, Hugging Face)
 * creates its own RestClient with its own base URL from this factory.
 */
@Configuration(proxyBeanMethods = false)
public class HttpClientConfig {

	/** Creates RestClients for external sources. */
	public interface ExternalRestClientFactory {
		RestClient create(String baseUrl);
	}

	@Bean
	public ExternalRestClientFactory externalRestClientFactory(HttpProperties props) {
		HttpClient jdkClient = HttpClient.newBuilder()
			.connectTimeout(props.connectTimeout())
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(jdkClient);
		requestFactory.setReadTimeout(props.readTimeout());
		return baseUrl -> RestClient.builder()
			.baseUrl(baseUrl)
			.requestFactory(requestFactory)
			.defaultHeader(HttpHeaders.USER_AGENT, props.userAgent())
			.build();
	}

	@Bean
	RetryingHttpExecutor retryingHttpExecutor(HttpProperties props, Clock clock) {
		return new RetryingHttpExecutor(props, clock);
	}
}
