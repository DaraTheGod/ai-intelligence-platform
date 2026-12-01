package com.aiplatform.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call what (Phase 1, private single-owner setup).
 * <ul>
 *   <li>{@code /api/v1/admin/**}: requires the local admin login (HTTP Basic).</li>
 *   <li>Read-only {@code GET /api/v1/**}: open. The server binds to 127.0.0.1, so only this computer can reach it.</li>
 *   <li>Health check, OpenAPI description and Swagger UI: open (local only).</li>
 *   <li>Everything else: denied by default.</li>
 * </ul>
 * No sessions or cookies are used, so CSRF protection (which defends cookie-based logins) is not needed.
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)   // not needed for command-line sync runs
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		http
			.authorizeHttpRequests(auth -> auth
				.requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/v1/**").permitAll()
				.requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
				.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**").permitAll()
				.requestMatchers("/error").permitAll()
				.anyRequest().denyAll())
			.httpBasic(Customizer.withDefaults())
			.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.csrf(csrf -> csrf.disable())
			.formLogin(form -> form.disable())
			.logout(logout -> logout.disable());
		return http.build();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		// Default delegating encoder (bcrypt): the plain password is only held until hashed at startup.
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

	@Bean
	UserDetailsService adminUser(AdminProperties admin, PasswordEncoder encoder) {
		return new InMemoryUserDetailsManager(User.withUsername(admin.username())
			.password(encoder.encode(admin.password()))
			.roles("ADMIN")
			.build());
	}
}
