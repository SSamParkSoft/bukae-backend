package com.java.bukae.user.repository.mall;

import com.java.bukae.product.entity.MallType;
import com.java.bukae.user.entity.mall.UserMallConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * [사용자 쇼핑몰 설정 리포지토리]
 * <p>
 * UserMallConfig 엔티티에 대한 데이터 액세스 계층입니다.
 * </p>
 */
@Repository
public interface UserMallConfigRepository extends JpaRepository<UserMallConfig, Long> {

    /**
     * 특정 유저의 특정 몰 설정 조회
     * <p>
     * Upsert(저장/수정) 로직 및 검색 시 트래킹 ID 추출을 위해 사용됩니다.
     * </p>
     *
     * @param userId   사용자의 UUID
     * @param mallType 쇼핑몰 타입 (Enum)
     * @return {@link Optional}을 반환하여 호출 측에서 null 체크를 강제함
     */
    Optional<UserMallConfig> findByUserIdAndMallType(UUID userId, MallType mallType);

    /**
     * 유저의 모든 쇼핑몰 설정 조회
     * <p>
     * 마이페이지 내 설정 목록 렌더링 시 사용됩니다.
     * </p>
     *
     * @param userId 사용자의 UUID
     * @return 설정된 모든 몰 리스트 (없을 경우 빈 리스트 반환)
     */
    List<UserMallConfig> findAllByUserId(UUID userId);

    /**
     * 설정 존재 여부 확인
     *
     * @param userId   사용자의 UUID
     * @param mallType 쇼핑몰 타입
     * @return 존재 여부 (boolean)
     */
    boolean existsByUserIdAndMallType(UUID userId, MallType mallType);
}