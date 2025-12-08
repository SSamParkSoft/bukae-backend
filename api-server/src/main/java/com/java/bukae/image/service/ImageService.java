package com.java.bukae.image.service;

import com.java.bukae.exception.ResourceNotFoundException;
import com.java.bukae.image.dto.ImageRequest;
import com.java.bukae.image.entity.Image;
import com.java.bukae.image.repository.ImageRepository;
import com.java.bukae.product.entity.Product;
import com.java.bukae.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 이미지 관련 비즈니스 로직을 처리하는 서비스
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ImageService {

    private final ImageRepository imageRepository;
    private final ProductRepository productRepository;

    /**
     * 새로운 이미지를 생성하고 저장합니다.
     * 상품 ID를 통해 연관관계를 설정합니다.
     */
    @Transactional
    public Image createImage(ImageRequest request) {
        Product product = productRepository.findById(request.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + request.getProductId()));

        Image image = Image.builder()
                .product(product)
                .url(request.getUrl())
                .filename(request.getFilename())
                .analysis(request.getAnalysis())
                .build();

        return imageRepository.save(image);
    }

    /**
     * 페이징이 적용된 모든 이미지 목록을 조회합니다.
     */
    @Transactional(readOnly = true)
    public Page<Image> getAllImages(Pageable pageable) {
        return imageRepository.findAll(pageable);
    }

    /**
     * ID(TSID)로 특정 이미지를 조회합니다.
     */
    @Transactional(readOnly = true)
    public Image getImageById(Long id) {
        return imageRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Image not found with id: " + id));
    }

    /**
     * 이미지 정보를 수정합니다. (ID는 DTO에 포함)
     */
    @Transactional
    public Image updateImage(ImageRequest request) {
        if (request.getId() == null) {
            throw new IllegalArgumentException("수정 시 이미지 ID는 필수입니다.");
        }

        Image image = getImageById(request.getId());

        image.setUrl(request.getUrl());
        image.setFilename(request.getFilename());

        if (request.getAnalysis() != null) {
            image.setAnalysis(request.getAnalysis());
        }

        return image;
    }

    /**
     * 특정 이미지를 삭제합니다.
     */
    @Transactional
    public void deleteImage(Long id) {
        Image image = getImageById(id);
        imageRepository.delete(image);
        log.info("이미지 삭제 완료: ID={}", id);
    }
}