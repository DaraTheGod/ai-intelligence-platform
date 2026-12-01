package com.aiplatform.common.time;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * One shared clock (UTC). Code asks this bean for "now" instead of calling Instant.now() directly,
 * so tests can use a fixed clock and timestamps become predictable.
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}
}
