package com.java.bookae.config;

import com.java.bookae.product.entity.Product;
import com.java.bookae.product.entity.ShoppingMall;
import com.java.bookae.product.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.UUID;

@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger logger = LoggerFactory.getLogger(DataInitializer.class);
    private final ProductRepository productRepository;

    // 미리 정의된 테스트용 상품 ID
    public static final UUID DUMMY_PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    public DataInitializer(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    @Override
    public void run(String... args) throws Exception {
        if (productRepository.count() == 0) {
            logger.info("데이터베이스에 상품이 없어 테스트용 상품을 생성합니다.");
            Product testProduct = Product.builder()
                    .id(DUMMY_PRODUCT_ID)
                    .name("테스트 상품")
                    .description("이 상품은 개발 및 테스트용으로 자동 생성된 데이터입니다.")
                    .shoppingMall(ShoppingMall.COUPANG) // 기본값 설정
                    .rating(4.5)
                    .reviewCount(100)
                    .price(29900L)
                    .images(new ArrayList<>())
                    .build();
            productRepository.save(testProduct);
            logger.info("테스트 상품 생성 완료. ID: {}", DUMMY_PRODUCT_ID);
        } else {
            logger.info("데이터베이스에 이미 상품 데이터가 존재합니다. 초기화를 건너뜁니다.");
        }
    }
}
