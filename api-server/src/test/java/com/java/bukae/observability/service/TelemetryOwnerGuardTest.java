package com.java.bukae.observability.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TelemetryOwnerGuardTest {

    @Mock private UserRepository userRepository;
    @Mock private ProjectRepository projectRepository;

    @Test
    void aiRejectsWorkflowLinkageWithoutOwner() {
        TelemetryOwnerGuard guard = new TelemetryOwnerGuard(userRepository, projectRepository);

        assertThatThrownBy(() -> guard.verifyAi(null, null, "workflow", null, null))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void projectOwnerMismatchIsRejectedBeforeShareLock() {
        UUID ownerId = UUID.randomUUID();
        UUID requestUserId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(projectRepository.findUserIdByProjectId(projectId)).thenReturn(Optional.of(ownerId));
        TelemetryOwnerGuard guard = new TelemetryOwnerGuard(userRepository, projectRepository);

        assertThatThrownBy(() -> guard.verifyProduct(requestUserId, projectId))
                .isInstanceOf(BusinessException.class);
        org.mockito.Mockito.verifyNoInteractions(userRepository);
    }

    @Test
    void inactiveOwnerIsRejected() {
        UUID userId = UUID.randomUUID();
        when(userRepository.findByIdForShare(userId)).thenReturn(Optional.of(User.builder()
                .id(userId).email("inactive@example.test").name("inactive")
                .provider("google").providerId("subject").status(UserStatus.WITHDRAWN).build()));
        TelemetryOwnerGuard guard = new TelemetryOwnerGuard(userRepository, projectRepository);

        assertThatThrownBy(() -> guard.verifyProduct(userId, null))
                .isInstanceOf(BusinessException.class);
        verify(userRepository).findByIdForShare(userId);
    }
}
