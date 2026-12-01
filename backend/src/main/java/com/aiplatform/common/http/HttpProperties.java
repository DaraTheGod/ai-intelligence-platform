package com.aiplatform.common.http;

import java.time.Duration;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings for calls to external APIs (OpenRouter, Hugging Face). Defaults are in application.yml.
 *
 * @param connectTimeout  how long to wait to open a connection
 * @param readTimeout     how long to wait for a response
 * @param userAgent       generic client name sent to sources (contains no personal data)
 * @param maxRetries      extra attempts after the first one, for 429 / 5xx / network errors
 * @param initialBackoff  first wait between attempts; doubles each retry (1s, 2s, 4s)
 * @param jitter          random +/- fraction added to waits so retries don't line up (0.2 = 20%)
 * @param maxRetryWait    longest the server may ask us to wait; if it asks for longer, we give up instead
 */
@Validated
@ConfigurationProperties(prefix = "app.http")
public record HttpProperties(
		@NotNull Duration connectTimeout,
		@NotNull Duration readTimeout,
		@NotBlank String userAgent,
		@Min(0) @Max(10) int maxRetries,
		@NotNull Duration initialBackoff,
		@DecimalMin("0.0") @DecimalMax("0.9") double jitter,
		@NotNull Duration maxRetryWait) {
}
