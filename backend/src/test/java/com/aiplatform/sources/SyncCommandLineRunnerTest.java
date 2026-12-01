package com.aiplatform.sources;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiplatform.sources.SyncCommandLineRunner.JobRef;
import org.junit.jupiter.api.Test;

class SyncCommandLineRunnerTest {

	@Test
	void parsesAnOrderedJobList() {
		assertThat(JobRef.parseList(" openrouter:providers, OpenRouter:Models ,openrouter:endpoints"))
			.containsExactly(new JobRef("openrouter", "providers"), new JobRef("openrouter", "models"),
					new JobRef("openrouter", "endpoints"));
	}

	@Test
	void rejectsMalformedInput() {
		assertThatThrownBy(() -> JobRef.parseList("openrouter")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> JobRef.parseList("openrouter:")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> JobRef.parseList(":models")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> JobRef.parseList(" , ")).isInstanceOf(IllegalArgumentException.class);
	}
}
