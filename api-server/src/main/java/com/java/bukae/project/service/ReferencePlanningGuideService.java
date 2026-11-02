package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.ReferencePlanningGuideResponse;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** 기존 분석 공개/권한 정책을 재사용하는 읽기 전용 기획 지침 경계. */
@Service
public class ReferencePlanningGuideService {
    public static final String VERSION = "reference-analysis-planning-guide.v1";
    private final ReferenceIntelligenceService analyses;
    private final ReferencePlanningGuideResponse guide;

    public ReferencePlanningGuideService(ReferenceIntelligenceService analyses,
            @Value("classpath:prompts/reference-analysis-planning-guide.v1.md") Resource resource) throws IOException {
        this.analyses = analyses;
        // 원본이 없으면 시작을 실패시킨다. 웹/MCP별 사본이나 fallback으로 버전이 갈라지지 않게 한다.
        this.guide = new ReferencePlanningGuideResponse(VERSION, resource.getContentAsString(StandardCharsets.UTF_8).stripTrailing());
    }

    public ReferencePlanningGuideResponse getGuide(UUID owner, UUID analysisId) {
        var analysis = analyses.getIndividual(owner, analysisId);
        if (analysis.failure() != null && ReferenceAnalysisResponse.VERSION_UNSUPPORTED_CODE.equals(analysis.failure().code())) {
            throw new BusinessException(ErrorCode.REFERENCE_ANALYSIS_VERSION_UNSUPPORTED);
        }
        if (analysis.status() != ReferenceAnalysisStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "완료된 분석만 기획 지침을 조회할 수 있습니다.");
        }
        if (analysis.result() == null || !ReferenceAnalysisResponse.CANONICAL_RESULT_SCHEMA_VERSION.equals(
                analysis.result().get("schemaVersion"))) {
            throw new BusinessException(ErrorCode.REFERENCE_ANALYSIS_VERSION_UNSUPPORTED);
        }
        // 완료/호환 여부와 플랜 거부를 구분한다. 조회 자체는 artifact 사용 기록을 만들지 않는다.
        if (!analysis.promptAvailable()) throw new BusinessException(ErrorCode.PRO_SUBSCRIPTION_REQUIRED);
        return guide;
    }
}
