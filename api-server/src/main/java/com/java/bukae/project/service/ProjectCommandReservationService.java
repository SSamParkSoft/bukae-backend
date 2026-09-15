package com.java.bukae.project.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.ProjectCommandReservation;
import com.java.bukae.project.repository.ProjectCommandReservationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class ProjectCommandReservationService {

    private static final long RESERVATION_TTL_MINUTES = 5;

    private final ProjectCommandReservationRepository reservationRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate reservationTransactionTemplate;
    private final TransactionTemplate releaseTransactionTemplate;

    public ProjectCommandReservationService(
            ProjectCommandReservationRepository reservationRepository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager
    ) {
        this.reservationRepository = reservationRepository;
        this.objectMapper = objectMapper;
        this.reservationTransactionTemplate = new TransactionTemplate(transactionManager);
        this.reservationTransactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.releaseTransactionTemplate = new TransactionTemplate(transactionManager);
        this.releaseTransactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void reserveOrThrow(
            UUID projectId,
            UUID userId,
            String commandType,
            Map<String, Object> semanticPayload
    ) {
        ReservationKey reservationKey = buildReservationKey(projectId, userId, commandType, semanticPayload);
        if (!tryReserve(projectId, userId, commandType, reservationKey)) {
            throw new BusinessException(
                    ErrorCode.TOO_MANY_REQUESTS,
                    "동일한 요청이 이미 처리 중입니다. 잠시 후 현재 상태를 다시 조회해 주세요."
            );
        }
        registerReleaseAfterTransaction(reservationKey.commandKey());
    }

    private boolean tryReserve(
            UUID projectId,
            UUID userId,
            String commandType,
            ReservationKey reservationKey
    ) {
        try {
            return Boolean.TRUE.equals(reservationTransactionTemplate.execute(status -> {
                reservationRepository.deleteByExpiresAtBefore(LocalDateTime.now());
                if (reservationRepository.existsByCommandKey(reservationKey.commandKey())) {
                    log.info("project command reservation duplicate suppressed: project_id={} user_id={} command_type={}",
                            projectId, userId, commandType);
                    return false;
                }
                reservationRepository.saveAndFlush(ProjectCommandReservation.reserve(
                        projectId,
                        userId,
                        commandType,
                        reservationKey.commandKey(),
                        reservationKey.payloadDigest(),
                        LocalDateTime.now().plusMinutes(RESERVATION_TTL_MINUTES)
                ));
                return true;
            }));
        } catch (DataIntegrityViolationException exception) {
            if (reservationRepository.existsByCommandKey(reservationKey.commandKey())) {
                log.info("concurrent project command reservation duplicate suppressed: project_id={} user_id={} command_type={}",
                        projectId, userId, commandType);
                return false;
            }
            throw exception;
        }
    }

    private void registerReleaseAfterTransaction(String commandKey) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            release(commandKey);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                release(commandKey);
            }
        });
    }

    private void release(String commandKey) {
        releaseTransactionTemplate.executeWithoutResult(status -> reservationRepository.deleteByCommandKey(commandKey));
    }

    private ReservationKey buildReservationKey(
            UUID projectId,
            UUID userId,
            String commandType,
            Map<String, Object> semanticPayload
    ) {
        try {
            Map<String, Object> canonical = new LinkedHashMap<>();
            canonical.put("projectId", projectId.toString());
            canonical.put("userId", userId.toString());
            canonical.put("commandType", commandType);
            canonical.put("payload", semanticPayload != null ? semanticPayload : Map.of());
            String canonicalPayload = objectMapper.writer()
                    .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                    .writeValueAsString(canonical);
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonicalPayload.getBytes(StandardCharsets.UTF_8)));
            return new ReservationKey(commandType + ":" + projectId + ":" + digest.substring(0, 48), digest);
        } catch (Exception exception) {
            throw new IllegalStateException("failed to build project command reservation key", exception);
        }
    }

    private record ReservationKey(String commandKey, String payloadDigest) {
    }
}
