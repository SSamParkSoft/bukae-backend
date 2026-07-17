package com.java.bukae.observability.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Stable share-lock boundary for all retained telemetry writes. */
@Component
public class TelemetryOwnerGuard {

    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;

    public TelemetryOwnerGuard(UserRepository userRepository, ProjectRepository projectRepository) {
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
    }

    public void verifyAi(UUID requestUserId, UUID projectId, String workflowId,
                         String workflowRunId, String artifactStorageKey) {
        if ((hasText(workflowId) || hasText(workflowRunId) || hasText(artifactStorageKey))
                && requestUserId == null && projectId == null) {
            throw rejected("AI telemetry linkage has no resolvable owner");
        }
        verify(requestUserId, projectId, null, null);
    }

    public void verifyProduct(UUID requestUserId, UUID projectId) {
        verify(requestUserId, projectId, null, null);
    }

    public void verifyAudit(UUID actorUserId, UUID targetUserId, UUID projectId) {
        verify(null, projectId, actorUserId, targetUserId);
    }

    private void verify(UUID requestUserId, UUID projectId, UUID actorUserId, UUID targetUserId) {
        Set<UUID> linkedUsers = new TreeSet<>(Comparator.comparing(UUID::toString));
        add(linkedUsers, requestUserId);
        add(linkedUsers, actorUserId);
        add(linkedUsers, targetUserId);

        if (projectId != null) {
            UUID ownerId = projectRepository.findUserIdByProjectId(projectId)
                    .orElseThrow(() -> rejected("telemetry project owner not found"));
            if (requestUserId != null && !requestUserId.equals(ownerId)) {
                throw rejected("telemetry user does not own project");
            }
            linkedUsers.add(ownerId);
        }

        for (UUID userId : linkedUsers) {
            var user = userRepository.findByIdForShare(userId)
                    .orElseThrow(() -> rejected("telemetry owner not found"));
            if (user.getStatus() != UserStatus.ACTIVE) {
                throw rejected("telemetry owner is not active");
            }
        }
    }

    private void add(Set<UUID> ids, UUID id) {
        if (id != null) {
            ids.add(id);
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private BusinessException rejected(String message) {
        return new BusinessException(ErrorCode.ACCESS_DENIED, message);
    }
}
