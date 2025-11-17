package com.java.bookae.image.service;

import com.java.bookae.exception.ResourceNotFoundException;
import com.java.bookae.image.dto.ImageRequest;
import com.java.bookae.image.entity.Image;
import com.java.bookae.image.repository.ImageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * 이미지 관련 비즈니스 로직을 처리하는 서비스
 */
@Service
@RequiredArgsConstructor
public class ImageService {

    private final ImageRepository imageRepository;

    /**
     * 새로운 이미지를 생성합니다.
     * @param request 이미지 생성 요청 정보
     * @return 생성된 이미지 엔티티
     */
    @Transactional
    public Image createImage(ImageRequest request) {
        Image image = Image.builder()
                .url(request.getUrl())
                .filename(request.getFilename())
                .build();
        return imageRepository.save(image);
    }

    /**
     * 모든 이미지 목록을 조회합니다.
     * @return 이미지 엔티티 목록
     */
    @Transactional(readOnly = true)
    public List<Image> getAllImages() {
        return imageRepository.findAll();
    }

    /**
     * ID로 특정 이미지를 조회합니다.
     * @param id 조회할 이미지의 ID
     * @return 조회된 이미지 엔티티
     * @throws ResourceNotFoundException 해당 ID의 이미지가 없을 경우
     */
    @Transactional(readOnly = true)
    public Image getImageById(UUID id) {
        return imageRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Image not found with id: " + id));
    }

    /**
     * 특정 이미지의 정보를 수정합니다.
     * @param id 수정할 이미지의 ID
     * @param request 수정할 이미지 정보
     * @return 수정된 이미지 엔티티
     */
    @Transactional
    public Image updateImage(UUID id, ImageRequest request) {
        Image image = getImageById(id);
        image.setUrl(request.getUrl());
        image.setFilename(request.getFilename());
        return imageRepository.save(image);
    }

    /**
     * 특정 이미지를 삭제합니다.
     * @param id 삭제할 이미지의 ID
     */
    @Transactional
    public void deleteImage(UUID id) {
        Image image = getImageById(id);
        imageRepository.delete(image);
    }
}
