package com.java.bukae.agent.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * [에이전트 비동기 작업 엔티티]
 * <p>
 * 사용자가 입력한 영상 및 상품 정보를 저장하고, 에이전트 파이프라인(Ray)의 분석 진행 상태를 보존합니다.
 * </p>
 */
@Entity
@Table(name = "agent_jobs", indexes = {
        @Index(name = "idx_agent_jobs_user_id", columnList = "userId")
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AgentJob extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(columnDefinition = "uuid")
    private UUID id;

    // 인증 토큰 등에서 추출된 소유자 UUID
    @Column(nullable = false, columnDefinition = "uuid")
    private UUID userId;

    // 작업 진행 메인 상태
    @Setter
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private JobStatus status = JobStatus.PENDING;

    // [입력 데이터 파트]
    @Column(nullable = false, length = 2048)
    private String videoUrl;

    @Column(length = 2048)
    private String productInfoUrl;

    @Column(columnDefinition = "TEXT")
    private String productInfoText;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<String> productImageUrls;

    // [결과 데이터 파트] (분석된 Skeleton JSON, 가이드 JSON 등 병합 저장용)
    @Setter
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> resultData;

    @Setter
    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    // ================= [비즈니스 로직 편의 메서드] =================

    /**
     * 작업 실패 (에러 메시지 기록)
     */
    public void fail(String errorMsg) {
        this.status = JobStatus.FAILED;
        this.errorMessage = errorMsg;
    }

    /**
     * 단계 이동 (상태 갱신)
     */
    public void advanceTo(JobStatus nextStatus) {
        this.status = nextStatus;
    }

    /**
     * 명시적인 상태 변경 (인터뷰 응답 시 롤백용)
     */
    public void updateStatus(JobStatus nextStatus) {
        this.status = nextStatus;
    }
}
