package com.aiplatform.integrations.openrouter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.aiplatform.catalogue.CatalogueWriteRepository.ModalityRow;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class OpenRouterNormalizerTest {

	private final JsonMapper mapper = JsonMapper.builder().build();

	private JsonNode json(String s) {
		return mapper.readTree(s);
	}

	@Test
	void routerWhenAuthorIsOpenRouterOrPriceIsVariable() {
		JsonNode free = json("{\"pricing\":{\"prompt\":\"0\",\"completion\":\"0\"}}");
		JsonNode variable = json("{\"pricing\":{\"prompt\":\"-1\",\"completion\":\"-1\"}}");
		JsonNode normal = json("{\"pricing\":{\"prompt\":\"0.00000006\",\"completion\":\"0.00000018\"}}");
		assertThat(OpenRouterNormalizer.isRouter(OpenRouterModelId.parse("openrouter/free"), free)).isTrue();
		assertThat(OpenRouterNormalizer.isRouter(OpenRouterModelId.parse("nvidia/switchyard"), variable)).isTrue();
		assertThat(OpenRouterNormalizer.isRouter(OpenRouterModelId.parse("liquid/lfm-3-1.7b"), normal)).isFalse();
	}

	@Test
	void onlyTheExactOfferingSuffixIsRemovedFromNames() {
		assertThat(OpenRouterNormalizer.baseDisplayName("OpenAI: o4 Mini (batch)", "batch")).isEqualTo("OpenAI: o4 Mini");
		assertThat(OpenRouterNormalizer.baseDisplayName("Ant: LingDT (free)", "free")).isEqualTo("Ant: LingDT");
		assertThat(OpenRouterNormalizer.baseDisplayName("Model (free tier)", "free")).isEqualTo("Model (free tier)");
		assertThat(OpenRouterNormalizer.baseDisplayName(null, "free")).isNull();
	}

	@Test
	void unknownModalityWordsBecomeOtherWithTheirRawWordKept() {
		List<ModalityRow> rows = OpenRouterNormalizer.modalities(json("""
				{"architecture":{"input_modalities":["text","image"],"output_modalities":["decisions"]}}"""));
		assertThat(rows).containsExactly(
				new ModalityRow("input", "text", "text"),
				new ModalityRow("input", "image", "image"),
				new ModalityRow("output", "other", "decisions"));
	}

	@Test
	void emptyStringsAndNullsAreNotStated() {
		JsonNode m = json("{\"hugging_face_id\":\"\",\"name\":\"  X \",\"description\":null}");
		assertThat(OpenRouterNormalizer.text(m, "hugging_face_id")).isNull();
		assertThat(OpenRouterNormalizer.text(m, "description")).isNull();
		assertThat(OpenRouterNormalizer.text(m, "name")).isEqualTo("X");
		assertThat(OpenRouterModelsJob.stated(m.path("hugging_face_id"))).isNull();
		assertThat(OpenRouterModelsJob.stated(m.path("missing"))).isNull();
	}

	@Test
	void contextLengthMustBeAPositiveWholeNumber() {
		assertThat(OpenRouterNormalizer.positiveLong(json("{\"c\":131072}"), "c")).isEqualTo(131072L);
		assertThat(OpenRouterNormalizer.positiveLong(json("{\"c\":0}"), "c")).isNull();
		assertThat(OpenRouterNormalizer.positiveLong(json("{\"c\":\"131072\"}"), "c")).isNull();
	}

	@Test
	void aliasTargetIsReadFromTheObjectShapeSeenInRealData() {
		assertThat(OpenRouterNormalizer.aliasTargetSlug(json(
				"{\"alias_target\":{\"name\":\"Google: Gemini 4 Hydrogen\",\"slug\":\"google/gemini-4-hydrogen\"}}")))
			.isEqualTo("google/gemini-4-hydrogen");
		assertThat(OpenRouterNormalizer.aliasTargetSlug(json("{}"))).isNull();
	}
}
