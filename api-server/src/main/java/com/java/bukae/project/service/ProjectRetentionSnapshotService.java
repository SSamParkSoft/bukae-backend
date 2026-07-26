package com.java.bukae.project.service;

import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.entity.ProjectRetentionPlan;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

@Service
@Slf4j
public class ProjectRetentionSnapshotService {

    private static final Set<ProductCode> PRO_PRODUCTS =
            EnumSet.of(ProductCode.PRO_MONTHLY, ProductCode.PRO_SIX_MONTH);

    private final SubscriptionRepository subscriptionRepository;
    private final MeterRegistry meterRegistry;

    @Autowired
    public ProjectRetentionSnapshotService(
            SubscriptionRepository subscriptionRepository,
            MeterRegistry meterRegistry
    ) {
        this.subscriptionRepository = subscriptionRepository;
        this.meterRegistry = meterRegistry;
    }

    public ProjectRetentionSnapshotService(
            BenchmarkAnalysisRepository ignoredAnalysisRepository,
            BenchmarkSubmissionRepository ignoredSubmissionRepository,
            SubscriptionRepository subscriptionRepository
    ) {
        this(subscriptionRepository, new SimpleMeterRegistry());
    }

    @Transactional
    public void captureOnProjectCompletion(Project project, GenerationRequest generationRequest) {
        UUID sourceGenerationRequestId = generationRequest.getGenerationRequestId();
        ProjectPlatformType platformType = generationRequest.getPlatformType();
        LocalDateTime completedAt = generationRequest.getCompletedAt();
        if (sourceGenerationRequestId == null) {
            throw new IllegalStateException("완료 generation source가 없습니다.");
        }
        if (platformType == null) {
            meterRegistry.counter("bukae.project.retention.generation_platform_missing").increment();
            log.warn("generation platform 누락으로 retention ACTIVE snapshot을 만들지 않습니다: project_id={} generation_request_id={}",
                    project.getProjectId(), sourceGenerationRequestId);
            return;
        }
        if (project.getPlatformType() == null || project.getPlatformType() != platformType) {
            throw new IllegalStateException("완료 generation platform이 project snapshot과 일치하지 않습니다.");
        }
        if (completedAt == null) {
            throw new IllegalStateException("완료 generation completedAt이 없습니다.");
        }

        ProjectRetentionPlan plan = subscriptionRepository
                .existsByUserIdAndProductCodeInAndServiceStartAtLessThanEqualAndServiceEndAtGreaterThan(
                        project.getUserId(), PRO_PRODUCTS, completedAt, completedAt)
                ? ProjectRetentionPlan.PRO
                : ProjectRetentionPlan.BETA;
        project.captureRetentionSnapshot(
                sourceGenerationRequestId,
                platformType,
                generationRequest.getBenchmarkAnalysisId(),
                plan,
                completedAt,
                completedAt.plusDays(plan.getRetentionDays())
        );
    }
}
