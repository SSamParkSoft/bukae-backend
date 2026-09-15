package com.java.bukae.project.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.ProjectCommandReservation;
import com.java.bukae.project.repository.ProjectCommandReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectCommandReservationServiceTest {

    @Mock
    private ProjectCommandReservationRepository reservationRepository;

    private TestTransactionManager transactionManager;
    private ProjectCommandReservationService reservationService;

    @BeforeEach
    void setUp() {
        transactionManager = new TestTransactionManager();
        reservationService = new ProjectCommandReservationService(
                reservationRepository,
                new ObjectMapper(),
                transactionManager
        );
    }

    @Test
    void reserveOrThrow_shouldReserveInOuterTransactionAndReleaseAfterItCompletes() {
        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            reservationService.reserveOrThrow(
                    projectId,
                    userId,
                    "submit_intake",
                    Map.of("category", "PRODUCT_PROMOTION")
            );

            verify(reservationRepository).saveAndFlush(any(ProjectCommandReservation.class));
            verify(reservationRepository, never()).deleteByCommandKey(anyString());
        });

        assertThat(transactionManager.propagationBehaviors()).containsExactly(
                TransactionDefinition.PROPAGATION_REQUIRED,
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );
        verify(reservationRepository).deleteByExpiresAtBefore(any());
        verify(reservationRepository).deleteByCommandKey(anyString());
    }

    @Test
    void reserveOrThrow_shouldRejectAlreadyReservedCommand() {
        given(reservationRepository.existsByCommandKey(anyString())).willReturn(true);

        assertThatThrownBy(() -> reservationService.reserveOrThrow(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "planning_refresh",
                Map.of("refreshMode", "more_options")
        ))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.TOO_MANY_REQUESTS));

        verify(reservationRepository, never()).saveAndFlush(any(ProjectCommandReservation.class));
    }

    @Test
    void reserveOrThrow_shouldTreatConcurrentUniqueConflictAsDuplicate() {
        given(reservationRepository.existsByCommandKey(anyString())).willReturn(false, true);
        given(reservationRepository.saveAndFlush(any(ProjectCommandReservation.class)))
                .willThrow(new DataIntegrityViolationException("duplicate reservation"));

        assertThatThrownBy(() -> reservationService.reserveOrThrow(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "request_generation",
                Map.of("briefVersionId", UUID.randomUUID().toString())
        ))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.TOO_MANY_REQUESTS));
    }

    private static class TestTransactionManager extends AbstractPlatformTransactionManager {
        private final List<Integer> propagationBehaviors = new ArrayList<>();
        private boolean active;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected boolean isExistingTransaction(Object transaction) {
            return active;
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            propagationBehaviors.add(definition.getPropagationBehavior());
            active = true;
        }

        @Override
        protected Object doSuspend(Object transaction) {
            active = false;
            return transaction;
        }

        @Override
        protected void doResume(Object transaction, Object suspendedResources) {
            active = true;
        }

        @Override
        protected void doCleanupAfterCompletion(Object transaction) {
            active = false;
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }

        private List<Integer> propagationBehaviors() {
            return propagationBehaviors;
        }
    }
}
