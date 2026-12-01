package com.aiplatform.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiplatform.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** D-1 (DECISIONS #43): only the two officially verified creator aliases are configured; the rest stay unmapped. */
@IntegrationTest
class IdentityPropertiesBindingIT {

	@Autowired
	IdentityProperties identity;

	@Test
	void onlyVerifiedAliasesAreMapped() {
		assertThat(identity.organizationAliases()).hasSize(2);
		assertThat(identity.organizationSlugForHfAuthor("deepseek-ai")).isEqualTo("deepseek");
		assertThat(identity.organizationSlugForHfAuthor("perplexity-ai")).isEqualTo("perplexity");
		// Unverified pairs: the Hugging Face author stays its own organization.
		assertThat(identity.organizationSlugForHfAuthor("zai-org")).isEqualTo("zai-org");
		assertThat(identity.organizationSlugForHfAuthor("LiquidAI")).isEqualTo("liquidai");
		assertThat(identity.organizationSlugForHfAuthor("baselabs")).isEqualTo("baselabs");
		assertThat(identity.organizationSlugForHfAuthor("meta-models")).isEqualTo("meta-models");
	}
}
