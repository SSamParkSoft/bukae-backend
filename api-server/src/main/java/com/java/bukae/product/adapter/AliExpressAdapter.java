package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.*;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.product.infrastructure.aliexpress.AliExpressClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import java.util.Collections;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    private final AliExpressClient aliExpressClient;

    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        String keyword = CollectionUtils.isEmpty(intent.keywords()) ? "" : intent.keywords().get(0);

        AliSearchRawResponse raw = aliExpressClient.fetchFromAliApi(keyword, intent.maxPrice(), userTrackingId);

        if (raw == null || CollectionUtils.isEmpty(raw.getProducts())) return Collections.emptyList();

        return raw.getProducts().stream()
                .map(item -> new ProductResponse(
                        item.getProductId(),
                        item.getProductTitle(),
                        parsePrice(item.getOriginalPrice()),
                        parsePrice(item.getSalePrice()),
                        "KRW",
                        item.getProductMainImageUrl(),
                        item.getPromotionLink(),
                        "AliExpress",
                        parseRating(item.getEvaluateRate())
                )).toList();
    }

    private Long parsePrice(String p) { try { return Double.valueOf(p).longValue(); } catch (Exception e) { return 0L; } }
    private Double parseRating(String r) { try { return Math.round((Double.parseDouble(r.replace("%",""))/20.0)*10)/10.0; } catch (Exception e) { return 0.0; } }

    @Override public List<ProductResponse> fetchTrending() { return Collections.emptyList(); }
    @Override public MallType getMallType() { return MallType.ALI_EXPRESS; }
}