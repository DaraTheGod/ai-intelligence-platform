package com.aiplatform.integrations.openrouter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OpenRouterModelIdTest {

	@Test
	void plainModel() {
		OpenRouterModelId id = OpenRouterModelId.parse("liquid/lfm-3-1.7b");
		assertThat(id.alias()).isFalse();
		assertThat(id.isOffering()).isFalse();
		assertThat(id.base()).isEqualTo("liquid/lfm-3-1.7b");
		assertThat(id.author()).isEqualTo("liquid");
	}

	@Test
	void offeringSuffixIsSeparatedFromTheModel() {
		OpenRouterModelId id = OpenRouterModelId.parse("openai/o4-mini:batch");
		assertThat(id.base()).isEqualTo("openai/o4-mini");
		assertThat(id.offering()).isEqualTo("batch");
		assertThat(id.raw()).isEqualTo("openai/o4-mini:batch");
	}

	@Test
	void aliasIsRecognised() {
		OpenRouterModelId id = OpenRouterModelId.parse("~google/gemini-hydrogen-latest");
		assertThat(id.alias()).isTrue();
		assertThat(id.base()).isEqualTo("google/gemini-hydrogen-latest");
		assertThat(id.author()).isEqualTo("google");
	}

	@Test
	void ourSlugIsLowercaseButTheRawIdIsKept() {
		OpenRouterModelId id = OpenRouterModelId.parse("Qwen/Qwen3-14B");
		assertThat(id.base()).isEqualTo("qwen/qwen3-14b");
		assertThat(id.raw()).isEqualTo("Qwen/Qwen3-14B");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "noslash", "/x", "x/", "a/b/c", "~" })
	void invalidIdsAreRejectedNotGuessed(String raw) {
		assertThatThrownBy(() -> OpenRouterModelId.parse(raw)).isInstanceOf(IllegalArgumentException.class);
	}
}
