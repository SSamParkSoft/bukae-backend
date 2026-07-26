package com.java.bukae.project.service;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectRetentionStatus;
import com.java.bukae.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProjectRetentionGuard {

    private final ProjectRepository projectRepository;
    private final ProjectRetentionFeatureGate featureGate;
    private final Clock applicationClock;

    public Project requireOwnedAndAccessible(UUID projectId, UUID userId) {
        Project project = projectRepository.findByProjectIdAndUserId(projectId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
        requireAccessible(project);
        return project;
    }

    public Project requireOwnedAndAccessibleForUpdate(UUID projectId, UUID userId) {
        Project project = projectRepository.findByProjectIdAndUserIdForUpdate(projectId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
        requireAccessible(project);
        return project;
    }

    public void requireAccessible(Project project) {
        if (isBlocked(project)) {
            throw new BusinessException(ErrorCode.PROJECT_EXPIRED);
        }
    }

    public boolean allowRuntimeWrite(Project project) {
        return !isBlocked(project);
    }

    public boolean isBlocked(Project project) {
        if (!featureGate.enforcementEnabled()) {
            return false;
        }
        if (project.getStatus() != com.java.bukae.project.entity.ProjectStatus.COMPLETED) {
            return false;
        }
        if (project.getRetentionStatus() == ProjectRetentionStatus.LEGACY_EXEMPT) {
            return false;
        }
        if (project.getRetentionStatus() != ProjectRetentionStatus.ACTIVE
                || project.getRetentionExpiresAt() == null) {
            return true;
        }
        return !project.getRetentionExpiresAt().isAfter(now());
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }
}
