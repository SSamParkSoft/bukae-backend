package com.java.bukae.user.repository.credit;

import com.java.bukae.user.entity.credit.CreditHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.UUID;

import com.java.bukae.user.entity.credit.CreditType;
import java.util.Optional;

public interface CreditHistoryRepository extends JpaRepository<CreditHistory, Long> {

    // [Page Optimization] 복합 인덱스(idx_credit_history_user_id_created_at) 활용
    // 전체 Count 대신 기간(from) 이후의 데이터만 Count 하여 성능 최적화
    Page<CreditHistory> findByUserIdAndCreatedAtAfter(UUID userId, LocalDateTime createdAt, Pageable pageable);

    /**
     * [환불용 원본 거래 조회]
     * 특정 Job(referenceId)으로 인해 차감된 내역을 찾습니다.
     * 인덱스가 없으므로 Table Full Scan 가능성이 있으나, referenceId는 UUID이므로 식별성은 높음.
     * (성능 이슈 발생 시 인덱스 추가 필요: idx_credit_history_ref_id)
     */
    Optional<CreditHistory> findByReferenceIdAndType(UUID referenceId, CreditType type);

    /**
     * [중복 환불 방지용 존재 여부 체크]
     * 해당 작업(referenceId)에 대해 이미 특정 타입(REFUND 등)의 기록이 있는지 확인합니다.
     */
    boolean existsByReferenceIdAndType(UUID referenceId, CreditType type);

    long countByUserId(UUID userId);
}
