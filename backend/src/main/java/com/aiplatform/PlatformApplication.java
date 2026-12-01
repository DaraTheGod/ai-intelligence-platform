package com.aiplatform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point of the backend.
 * <p>
 * {@code @ConfigurationPropertiesScan} finds our typed settings classes (e.g. {@code AdminProperties})
 * so values from application.yml / .env are validated at startup.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class PlatformApplication {

	public static void main(String[] args) {
		SpringApplication.run(PlatformApplication.class, args);
	}
}
