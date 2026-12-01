package com.aiplatform.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/**
 * Unit test (no database): the app must refuse to start without a proper admin password (P-7),
 * and the password must never appear in toString() output (which could end up in logs).
 */
class AdminPropertiesTest {

	@Configuration
	@EnableConfigurationProperties(AdminProperties.class)
	static class Config {
	}

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
		.withUserConfiguration(Config.class);

	@Test
	void missingPasswordStopsStartup() {
		runner.withPropertyValues("app.admin.username=admin", "app.admin.password=")
			.run(ctx -> assertThat(ctx).hasFailed()
				.getFailure().rootCause().hasMessageContaining("ADMIN_PASSWORD"));
	}

	@Test
	void shortPasswordStopsStartup() {
		runner.withPropertyValues("app.admin.username=admin", "app.admin.password=short")
			.run(ctx -> assertThat(ctx).hasFailed());
	}

	@Test
	void validPasswordStartsAndIsRedactedInToString() {
		runner.withPropertyValues("app.admin.username=admin", "app.admin.password=a-long-enough-password")
			.run(ctx -> {
				assertThat(ctx).hasNotFailed();
				String text = ctx.getBean(AdminProperties.class).toString();
				assertThat(text).doesNotContain("a-long-enough-password").contains("<redacted>");
			});
	}
}
