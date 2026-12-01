package com.aiplatform.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Rule 4 of P-12: which name pairs become review SUGGESTIONS (never automatic merges). */
class CandidateServiceTest {

	@Test
	void equalAfterNormalizing() {
		assertThat(CandidateService.similar("qwen3-14b", "Qwen3-14B")).isTrue();
		assertThat(CandidateService.similar("llama-3.1-8b-instruct", "Llama-3.1-8B-Instruct")).isTrue();
	}

	@Test
	void differingOnlyByAVersionLabel() {
		assertThat(CandidateService.similar("mistral-7b-instruct", "Mistral-7B-Instruct-v0.3")).isTrue();
		assertThat(CandidateService.similar("qwen3-4b-instruct", "Qwen3-4B-Instruct-2507")).isTrue();
	}

	@Test
	void genuinelyDifferentModelsAreNotSuggested() {
		assertThat(CandidateService.similar("qwen3-14b", "Qwen3-14B-Base")).isFalse();      // base vs instruct (#36)
		assertThat(CandidateService.similar("qwen3-14b", "Qwen3-140B")).isFalse();
		assertThat(CandidateService.similar("llama-3-8b", "Llama-3-8B-Instruct")).isFalse();
		assertThat(CandidateService.similar("", "x")).isFalse();
	}

	@Test
	void conflictSuffixesAreIgnoredWhenComparing() {
		assertThat(CandidateService.similar("model-x~hf", "model-x")).isTrue();
	}
}
