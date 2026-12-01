package com.aiplatform.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Local admin login for {@code /api/v1/admin/**} (decision P-7: no user accounts in Phase 1).
 * <p>
 * Values come from {@code ADMIN_USERNAME} / {@code ADMIN_PASSWORD} in the local, git-ignored {@code .env}.
 * The application refuses to start if the password is missing or too short, so an unprotected
 * admin API can never run by accident. The password value is never logged.
 */
@Validated
@ConfigurationProperties(prefix = "app.admin")
public record AdminProperties(
		@NotBlank(message = "ADMIN_USERNAME must be set in .env") String username,
		@NotBlank(message = "ADMIN_PASSWORD must be set in .env")
		@Size(min = 12, message = "ADMIN_PASSWORD must be at least 12 characters") String password) {

	/** Prevents the password from appearing if this object is ever printed or logged. */
	@Override
	public String toString() {
		return "AdminProperties[username=" + username + ", password=<redacted>]";
	}
}
