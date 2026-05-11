package com.java.bukae.project.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ContentCategoryTest {

    @Test
    @DisplayName("프론트 8개 카테고리 key는 서로 다른 Spring category로 매핑되어야 한다")
    void fromRaw_shouldMapFrontendKeysToDistinctCategories() {
        assertThat(ContentCategory.fromRaw("product-promo")).isEqualTo(ContentCategory.PRODUCT_PROMOTION);
        assertThat(ContentCategory.fromRaw("information")).isEqualTo(ContentCategory.INFORMATION);
        assertThat(ContentCategory.fromRaw("review")).isEqualTo(ContentCategory.REVIEW);
        assertThat(ContentCategory.fromRaw("vlog")).isEqualTo(ContentCategory.VLOG);
        assertThat(ContentCategory.fromRaw("self-narrative")).isEqualTo(ContentCategory.SELF_NARRATIVE);
        assertThat(ContentCategory.fromRaw("challenge-meme")).isEqualTo(ContentCategory.CHALLENGE_MEME);
        assertThat(ContentCategory.fromRaw("interview-talk")).isEqualTo(ContentCategory.INTERVIEW_TALK);
        assertThat(ContentCategory.fromRaw("tutorial")).isEqualTo(ContentCategory.TUTORIAL);
    }

    @Test
    @DisplayName("각 카테고리는 AI 프롬프트 선택용 variant key를 제공해야 한다")
    void planningVariantKey_shouldReturnPromptVariant() {
        assertThat(ContentCategory.INFORMATION.planningVariantKey()).isEqualTo("information");
        assertThat(ContentCategory.TUTORIAL.planningVariantKey()).isEqualTo("tutorial");
        assertThat(ContentCategory.SELF_NARRATIVE.planningVariantKey()).isEqualTo("self_narrative");
        assertThat(ContentCategory.CHALLENGE_MEME.planningVariantKey()).isEqualTo("challenge_meme");
        assertThat(ContentCategory.INTERVIEW_TALK.planningVariantKey()).isEqualTo("interview_talk");
    }

}
