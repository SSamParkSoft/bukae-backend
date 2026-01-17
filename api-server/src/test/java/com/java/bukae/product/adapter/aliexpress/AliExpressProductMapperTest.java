package com.java.bukae.product.adapter.aliexpress;

import com.java.bukae.product.dto.aliexpress.AliExpressProductResponse;
import com.java.bukae.product.dto.aliexpress.AliSearchRawItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;

class AliExpressProductMapperTest {

    private final AliExpressProductMapper mapper = new AliExpressProductMapper();

    @Test
    @DisplayName("toResponse: 가격, 평점(%), 판매량(Sales) 문자열을 숫자형으로 정확히 변환한다")
    void toResponse_shouldParseComplexData() {
        // given
        AliSearchRawItem item = new AliSearchRawItem();
        item.setProductId(12345L);
        item.setProductTitle("Complex Item");
        item.setProductMainImageUrl("https://img.com");

        AliSearchRawItem.SmallImageWrapper wrapper = new AliSearchRawItem.SmallImageWrapper();
        wrapper.setStringList(Collections.emptyList());
        item.setSmallImageWrapper(wrapper);

        item.setSalePrice("12345.67"); // Double String -> Long
        item.setOriginalPrice("invalid"); // Parse Error -> 0L
        item.setEvaluateRate("80%"); // "80%" -> 4.0
        item.setLastestVolume("1,000+ sold"); // "1,000+ sold" -> 1000

        // when
        AliExpressProductResponse product = (AliExpressProductResponse) mapper.toResponse(item);

        // then
        assertThat(product.salePrice()).isEqualTo(12345L); // 12345.67 -> 12345
        assertThat(product.getOriginalPrice()).isZero();
        assertThat(product.getRating()).isEqualTo(4.0);
        assertThat(product.getSalesVolume()).isEqualTo(1000);
    }
}
