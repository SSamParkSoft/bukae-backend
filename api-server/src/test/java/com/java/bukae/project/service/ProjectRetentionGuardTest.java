package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectRetentionStatus;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.repository.ProjectRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectRetentionGuardTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-07-26T00:00:00Z"), ZoneOffset.UTC);

    @Mock
    private ProjectRepository projectRepository;

    @Test
    void missing_and_non_owner_project_are_the_same_404_without_unscoped_lookup() {
        ProjectRetentionGuard guard = guard(true);
        given(projectRepository.findByProjectIdAndUserId(PROJECT_ID, OTHER_USER_ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> guard.requireOwnedAndAccessible(PROJECT_ID, OTHER_USER_ID))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        verify(projectRepository, never()).findById(PROJECT_ID);
    }

    @Test
    void owner_gets_410_only_after_owner_scoped_lookup_for_expired_project() {
        Project expired = Project.builder()
                .projectId(PROJECT_ID)
                .userId(OWNER_ID)
                .status(ProjectStatus.COMPLETED)
                .currentStep(ProjectCurrentStep.RESULT)
                .retentionStatus(ProjectRetentionStatus.ACTIVE)
                .retentionExpiresAt(java.time.LocalDateTime.of(2026, 7, 25, 23, 59))
                .build();
        ProjectRetentionGuard guard = guard(true);
        given(projectRepository.findByProjectIdAndUserId(PROJECT_ID, OWNER_ID)).willReturn(Optional.of(expired));

        assertThatThrownBy(() -> guard.requireOwnedAndAccessible(PROJECT_ID, OWNER_ID))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.PROJECT_EXPIRED));
    }

    @Test
    void enforcement_disabled_preserves_access_even_when_snapshot_is_expired() {
        Project expired = Project.builder()
                .projectId(PROJECT_ID)
                .userId(OWNER_ID)
                .status(ProjectStatus.COMPLETED)
                .currentStep(ProjectCurrentStep.RESULT)
                .retentionStatus(ProjectRetentionStatus.PURGED)
                .retentionExpiresAt(java.time.LocalDateTime.of(2026, 7, 25, 23, 59))
                .build();
        ProjectRetentionGuard guard = guard(false);
        given(projectRepository.findByProjectIdAndUserId(PROJECT_ID, OWNER_ID)).willReturn(Optional.of(expired));

        assertThat(guard.requireOwnedAndAccessible(PROJECT_ID, OWNER_ID)).isSameAs(expired);
    }

    @Test
    void owner_can_access_legacy_exempt_project_when_enforcement_is_enabled() {
        Project legacy = Project.builder()
                .projectId(PROJECT_ID)
                .userId(OWNER_ID)
                .status(ProjectStatus.COMPLETED)
                .currentStep(ProjectCurrentStep.RESULT)
                .retentionStatus(ProjectRetentionStatus.LEGACY_EXEMPT)
                .build();
        ProjectRetentionGuard guard = guard(true);
        given(projectRepository.findByProjectIdAndUserId(PROJECT_ID, OWNER_ID)).willReturn(Optional.of(legacy));

        assertThat(guard.requireOwnedAndAccessible(PROJECT_ID, OWNER_ID)).isSameAs(legacy);
    }

    @Test
    void in_progress_project_and_runtime_callback_remain_accessible_before_completion_snapshot() {
        Project inProgress = Project.builder()
                .projectId(PROJECT_ID)
                .userId(OWNER_ID)
                .status(ProjectStatus.GENERATION_IN_PROGRESS)
                .currentStep(ProjectCurrentStep.GENERATION)
                .build();
        ProjectRetentionGuard guard = guard(true);
        given(projectRepository.findByProjectIdAndUserId(PROJECT_ID, OWNER_ID)).willReturn(Optional.of(inProgress));

        assertThat(guard.requireOwnedAndAccessible(PROJECT_ID, OWNER_ID)).isSameAs(inProgress);
        assertThat(guard.allowRuntimeWrite(inProgress)).isTrue();
    }

    @Test
    void completed_project_without_retention_snapshot_is_blocked_when_enforcement_is_enabled() {
        Project incompleteSnapshot = Project.builder()
                .projectId(PROJECT_ID)
                .userId(OWNER_ID)
                .status(ProjectStatus.COMPLETED)
                .currentStep(ProjectCurrentStep.RESULT)
                .build();
        ProjectRetentionGuard guard = guard(true);
        given(projectRepository.findByProjectIdAndUserId(PROJECT_ID, OWNER_ID))
                .willReturn(Optional.of(incompleteSnapshot));

        assertThatThrownBy(() -> guard.requireOwnedAndAccessible(PROJECT_ID, OWNER_ID))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.PROJECT_EXPIRED));
    }

    private ProjectRetentionGuard guard(boolean enabled) {
        return new ProjectRetentionGuard(projectRepository, new ProjectRetentionFeatureGate(enabled), CLOCK);
    }
}
