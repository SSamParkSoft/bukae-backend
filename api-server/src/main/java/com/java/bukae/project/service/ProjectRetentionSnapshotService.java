package com.java.bukae.project.service;

import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkPlatformType;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectRetentionPlan;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProjectRetentionSnapshotService {

    private static final Set<BenchmarkPlatformType> SUPPORTED_PLATFORMS =
            EnumSet.of(BenchmarkPlatformType.INSTAGRAM, BenchmarkPlatformType.YOUTUBE, BenchmarkPlatformType.TIKTOK);
    private static final Set<ProductCode> PRO_PRODUCTS =
            EnumSet.of(ProductCode.PRO_MONTHLY, ProductCode.PRO_SIX_MONTH);

    private final BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    private final BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    private final SubscriptionRepository subscriptionRepository;

    @Transactional
    public void captureOnProjectCompletion(Project project, GenerationRequest generationRequest) {
        UUID analysisId = generationRequest.getBenchmarkAnalysisId();
        if (analysisId == null) {
            throw new IllegalStateException("완료 generation에 benchmark analysis 연결이 없습니다.");
        }

        BenchmarkAnalysis analysis = benchmarkAnalysisRepository.findById(analysisId)
                .filter(candidate -> project.getProjectId().equals(candidate.getProjectId()))
                .filter(candidate -> candidate.getStatus() == BenchmarkAnalysisStatus.COMPLETED)
                .orElseThrow(() -> new IllegalStateException("완료 generation의 benchmark analysis를 찾을 수 없습니다."));
        LocalDateTime completedAt = analysis.getCompletedAt();
        if (completedAt == null) {
            throw new IllegalStateException("완료 generation의 benchmark analysis completedAt이 없습니다.");
        }

        UUID submissionId = analysis.getBenchmarkSubmissionId();
        BenchmarkSubmission submission = submissionId == null
                ? null
                : benchmarkSubmissionRepository.findById(submissionId)
                .filter(candidate -> project.getProjectId().equals(candidate.getProjectId()))
                .orElse(null);
        if (submission == null || !SUPPORTED_PLATFORMS.contains(submission.getPlatformType())) {
            throw new IllegalStateException("완료 generation의 benchmark submission platform을 확정할 수 없습니다.");
        }

        ProjectRetentionPlan plan = subscriptionRepository
                .existsByUserIdAndProductCodeInAndServiceStartAtLessThanEqualAndServiceEndAtGreaterThan(
                        project.getUserId(), PRO_PRODUCTS, completedAt, completedAt)
                ? ProjectRetentionPlan.PRO
                : ProjectRetentionPlan.BETA;
        project.captureRetentionSnapshot(
                analysisId,
                plan,
                completedAt,
                completedAt.plusDays(plan.getRetentionDays())
        );
    }
}
