package com.java.bukae.user.repository.credit;

import com.java.bukae.user.entity.credit.CreditHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.UUID;

public interface CreditHistoryRepository extends JpaRepository<CreditHistory, Long> {

    // [Page Optimization] 복합 인덱스(idx_credit_history_user_id_created_at) 활용
    // 전체 Count 대신 기간(from) 이후의 데이터만 Count 하여 성능 최적화
    Page<CreditHistory> findByUserIdAndCreatedAtAfter(UUID userId, LocalDateTime createdAt, Pageable pageable);
}
