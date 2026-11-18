package com.java.bukae.user.service.account;

import com.java.bukae.feedback.FeedbackWriter;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.service.ProjectStorageAssetService;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanup;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanupStatus;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.AccountWithdrawalCleanupRepository;
import com.java.bukae.user.repository.account.AccountWithdrawalProjectDataRepository;
import com.java.bukae.user.repository.account.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class AccountWithdrawalCleanupServiceTest {

    @Mock private AccountWithdrawalCleanupRepository cleanupRepository;
    @Mock private UserRepository userRepository;
    @Mock private ProjectRepository projectRepository;
    @Mock private ProjectStorageAssetService storageAssetService;
    @Mock private AccountWithdrawalProjectDataRepository projectDataRepository;
    @Mock private FeedbackWriter feedbackWriter;
    private AccountWithdrawalCleanupService service;

    private UUID userId;
    private AccountWithdrawalCleanup cleanup;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        cleanup = AccountWithdrawalCleanup.builder()
                .cleanupId(UUID.randomUUID()).userId(userId)
                .status(AccountWithdrawalCleanupStatus.PENDING).attempts(0)
                .nextAttemptAt(Instant.now()).createdAt(Instant.now()).updatedAt(Instant.now()).build();
        service = new AccountWithdrawalCleanupService(cleanupRepository, userRepository, projectRepository, storageAssetService,
                projectDataRepository, feedbackWriter, new AccountWithdrawalFeatureGate(true, ""), new ImmediateTransactionManager());
        org.mockito.Mockito.lenient().when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(User.builder()
                .id(userId).email("withdrawn@example.test").name("withdrawn").provider("withdrawn")
                .providerId(userId.toString()).status(UserStatus.WITHDRAWN).build()));
        org.mockito.Mockito.lenient().when(cleanupRepository.findDueForUserForUpdateSkipLocked(any(), any(), any()))
                .thenReturn(Optional.of(cleanup));
        org.mockito.Mockito.lenient().when(cleanupRepository.findByIdForUpdate(cleanup.getCleanupId()))
                .thenReturn(Optional.of(cleanup));
        org.mockito.Mockito.lenient().when(projectRepository.findIdsByUserId(userId))
                .thenReturn(List.of(UUID.randomUUID()));
    }

    @Test
    void successfulRun_scrubsAndDeletesOnlyAfterStoragePasses() {
        assertThat(service.processOne(userId)).isTrue();
        verify(projectDataRepository).anonymizeRetainedTelemetry(any(), any());
        verify(projectDataRepository).deleteProjectData(any(), any());
        verify(feedbackWriter).deleteForWithdrawnUser(userId);
        assertThat(cleanup.getStatus()).isEqualTo(AccountWithdrawalCleanupStatus.COMPLETED);
    }

    @Test
    void storageFailure_leavesFinalDbStepUntouchedAndSchedulesRetry() {
        doThrow(new RuntimeException("storage")).when(storageAssetService)
                .deleteCanonicalProjectAssets(any(), any());

        assertThat(service.processOne(userId)).isFalse();
        verifyNoInteractions(projectDataRepository, feedbackWriter);
        assertThat(cleanup.getStatus()).isEqualTo(AccountWithdrawalCleanupStatus.RETRYABLE_FAILED);
        assertThat(cleanup.getLastError()).isEqualTo("RuntimeException");
    }

    @Test
    void feedbackDeletionFailure_schedulesCleanupRetry() {
        doThrow(new RuntimeException("feedback deletion")).when(feedbackWriter).deleteForWithdrawnUser(userId);

        assertThat(service.processOne(userId)).isFalse();
        assertThat(cleanup.getStatus()).isEqualTo(AccountWithdrawalCleanupStatus.RETRYABLE_FAILED);
    }

    private static class ImmediateTransactionManager implements PlatformTransactionManager {
        public TransactionStatus getTransaction(TransactionDefinition definition) { return new SimpleTransactionStatus(); }
        public void commit(TransactionStatus status) { }
        public void rollback(TransactionStatus status) { }
    }
}
