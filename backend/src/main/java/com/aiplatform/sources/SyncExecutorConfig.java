package com.aiplatform.sources;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.validation.annotation.Validated;

/**
 * A small, bounded pool of background threads for sync runs (no Redis/queue system, P-9).
 * Bounded on purpose: at most {@code executor-threads} runs execute at once, plus a short waiting list.
 */
@Configuration(proxyBeanMethods = false)
public class SyncExecutorConfig {

	@Validated
	@ConfigurationProperties(prefix = "app.sync")
	public record SyncProperties(@Min(1) @Max(8) int executorThreads) {
	}

	@Bean(name = "syncExecutor", destroyMethod = "shutdown")
	TaskExecutor syncExecutor(SyncProperties props) {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setThreadNamePrefix("sync-");
		executor.setCorePoolSize(props.executorThreads());
		executor.setMaxPoolSize(props.executorThreads());
		executor.setQueueCapacity(10);
		// On shutdown, interrupt running jobs; they stop at their next cancellation check.
		executor.setWaitForTasksToCompleteOnShutdown(false);
		executor.initialize();
		return executor;
	}
}
