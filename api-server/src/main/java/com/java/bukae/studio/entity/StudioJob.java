package com.java.bukae.studio.entity;

import com.java.bukae.common.BaseTimeEntity;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "studio_jobs", indexes = {
        @Index(name = "idx_studio_jobs_user_id", columnList = "userId")
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class StudioJob extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JobType jobType;

    // 단순 상태 변경은 Setter 허용 (경고 해결)
    @Setter
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private StudioJobStatus status = StudioJobStatus.PENDING;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private VideoEncodingRequestDto requestPayload;

    // 진행률 업데이트는 단순 변경이므로 Setter 허용
    @Setter
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> progressDetail;

    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    @Column(nullable = false)
    @Builder.Default
    private boolean videoCreated = false;

    @Column(length = 2048)
    private String resultVideoUrl;

    // ================= [비즈니스 로직 메서드] =================
    // setStatus, setProgressDetail은 위에서 @Setter로 대체됨 (경고 제거)

    /**
     * 작업 완료 처리 (URL 저장 및 상태 완료 변경)
     */
    public void complete(String resultVideoUrl) {
        if (this.status == StudioJobStatus.COMPLETED) {
            return;
        }
        this.resultVideoUrl = resultVideoUrl;
        this.status = StudioJobStatus.COMPLETED;
    }

    public void markVideoCreated() {
        if (this.videoCreated)
            return;
        this.videoCreated = true;
    }

    public void markVideoCreationFailed(String errorMessage) {
        Map<String, Object> updatedProgress = this.progressDetail == null
                ? new HashMap<>()
                : new HashMap<>(this.progressDetail);

        updatedProgress.put("videoAssetCreationFailed", true);
        updatedProgress.put("videoAssetErrorMessage", errorMessage);
        this.progressDetail = updatedProgress;
    }

    /**
     * 작업 실패 처리 (에러 메시지 저장 및 상태 실패 변경)
     */
    public void fail(String errorMessage) {
        this.errorMessage = errorMessage;
        this.status = StudioJobStatus.FAILED;
    }
}
