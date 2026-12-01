package com.aiplatform.integrations.huggingface;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.aiplatform.integrations.huggingface.HuggingFaceNormalizer.BaseModelRef;
import com.aiplatform.integrations.huggingface.HuggingFaceNormalizer.HfRepo;
import com.aiplatform.integrations.huggingface.HuggingFaceNormalizer.Relation;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class HuggingFaceNormalizerTest {

	private final JsonMapper mapper = JsonMapper.builder().build();

	private JsonNode json(String s) {
		return mapper.readTree(s);
	}

	static String fixture(String name) throws Exception {
		try (InputStream in = HuggingFaceNormalizerTest.class.getResourceAsStream("/fixtures/huggingface/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	@Test
	void realRepoRecordFromTheListApi() throws Exception {
		JsonNode list = mapper.readTree(fixture("list_qwen_text_generation.json"));
		HfRepo r = HuggingFaceNormalizer.parse(list.get(1));   // Qwen/Qwen3-14B (real sample)

		assertThat(r.repoId()).isEqualTo("Qwen/Qwen3-14B");
		assertThat(r.author()).isEqualTo("Qwen");
		assertThat(r.licenseValue()).isEqualTo("apache-2.0");
		assertThat(r.licenseOrigin()).isEqualTo("hf_card_data");
		assertThat(r.parameterCount()).isEqualTo(14768307200L);
		assertThat(r.gatedMode()).isEqualTo("none");
		assertThat(r.opennessStatus()).isEqualTo("open_weights");
		assertThat(r.baseModels()).containsExactly(new BaseModelRef("Qwen/Qwen3-14B-Base", Relation.FINETUNE));
		assertThat(r.isExcludedDerivative()).isFalse();
	}

	@Test
	void quantizedGgufRepoIsAnExcludedDerivative() throws Exception {
		JsonNode list = mapper.readTree(fixture("list_qwen_text_generation.json"));
		HfRepo r = HuggingFaceNormalizer.parse(list.get(3));
		assertThat(r.baseModels()).extracting(BaseModelRef::relation).contains(Relation.QUANTIZED);
		assertThat(r.isExcludedDerivative()).isTrue();
	}

	@Test
	void licenseFallsBackToTheTagAndRecordsThatOrigin() {
		HfRepo r = HuggingFaceNormalizer.parse(json("{\"id\":\"a/b\",\"tags\":[\"license:mit\"],\"cardData\":{}}"));
		assertThat(r.licenseValue()).isEqualTo("mit");
		assertThat(r.licenseOrigin()).isEqualTo("hf_tag");
		HfRepo none = HuggingFaceNormalizer.parse(json("{\"id\":\"a/b\"}"));
		assertThat(none.licenseValue()).isNull();
		assertThat(none.licenseOrigin()).isNull();
	}

	@Test
	void customLicenseKeepsNameAndLink() {
		HfRepo r = HuggingFaceNormalizer.parse(json("""
				{"id":"a/b","cardData":{"license":"other","license_name":"x-license","license_link":"https://example.org/l"}}"""));
		assertThat(r.licenseValue()).isEqualTo("other");
		assertThat(r.licenseName()).isEqualTo("x-license");
		assertThat(r.licenseLink()).isEqualTo("https://example.org/l");
	}

	@Test
	void gatedModesAndOpenness() {
		assertThat(HuggingFaceNormalizer.parse(json("{\"id\":\"a/b\",\"gated\":\"manual\"}")).opennessStatus())
			.isEqualTo("open_weights_gated");
		assertThat(HuggingFaceNormalizer.parse(json("{\"id\":\"a/b\",\"gated\":\"auto\"}")).gatedMode()).isEqualTo("auto");
		assertThat(HuggingFaceNormalizer.parse(json("{\"id\":\"a/b\"}")).opennessStatus()).isEqualTo("unknown");
		assertThat(HuggingFaceNormalizer.parse(json("{\"id\":\"a/b\",\"gated\":true}")).gatedMode()).isNull();
	}

	@Test
	void languagesAcceptAStringOrAList() {
		assertThat(HuggingFaceNormalizer.parse(json("{\"id\":\"a/b\",\"cardData\":{\"language\":\"km\"}}")).languages())
			.containsExactly("km");
		assertThat(HuggingFaceNormalizer.parse(json("{\"id\":\"a/b\",\"cardData\":{\"language\":[\"en\",\"km\"]}}")).languages())
			.containsExactly("en", "km");
	}

	@Test
	void baseModelFromCardDataOnlyHasUnspecifiedRelationUntilATagStatesIt() {
		HfRepo r = HuggingFaceNormalizer.parse(json("""
				{"id":"a/b","cardData":{"base_model":["x/base"]},"tags":["base_model:adapter:x/base","base_model:y/other"]}"""));
		assertThat(r.baseModels()).containsExactlyInAnyOrder(
				new BaseModelRef("x/base", Relation.ADAPTER), new BaseModelRef("y/other", Relation.UNSPECIFIED));
		assertThat(r.isExcludedDerivative()).isTrue();
	}

	@Test
	void onlyApprovedPipelineTagsMapToModalities() {
		assertThat(HuggingFaceNormalizer.modalities("image-text-to-text")).extracting(m -> m.direction() + ":" + m.modality())
			.containsExactly("input:text", "input:image", "output:text");
		assertThat(HuggingFaceNormalizer.modalities("text-to-speech")).isEmpty();
		assertThat(HuggingFaceNormalizer.modalities(null)).isEmpty();
	}

	@Test
	void repoWithoutAuthorNameIdIsRejected() {
		assertThatThrownBy(() -> HuggingFaceNormalizer.parse(json("{\"id\":\"noslash\"}"))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> HuggingFaceNormalizer.parse(json("{}"))).isInstanceOf(IllegalArgumentException.class);
	}
}
