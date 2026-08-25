package com.java.bukae.project.workflow.reference;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.project.workflow.ReferenceRecoveryProperties;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Default-disabled, literal identity and durable max-one recovery fence. */
@Service
public class ReferenceRecoveryOrchestrator {
    private final ReferenceRecoveryProperties properties;
    private final ReferenceAnalysisRepository analyses;
    private final CreditEventRepository events;
    private final AccountLifecycleFence lifecycleFence;
    private final ReferenceIntelligenceService referenceService;
    private final ReferenceTemporalHistoryRecoveryReader historyReader;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public ReferenceRecoveryOrchestrator(
            ReferenceRecoveryProperties properties,
            ReferenceAnalysisRepository analyses,
            CreditEventRepository events,
            AccountLifecycleFence lifecycleFence,
            ReferenceIntelligenceService referenceService,
            ReferenceTemporalHistoryRecoveryReader historyReader,
            Clock clock,
            PlatformTransactionManager transactionManager
    ) {
        this.properties = properties;
        this.analyses = analyses;
        this.events = events;
        this.lifecycleFence = lifecycleFence;
        this.referenceService = referenceService;
        this.historyReader = historyReader;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public RecoveryResult runOnce() {
        Target target = target();
        if (target == null) return RecoveryResult.NOOP;
        Claim claim = claim(target);
        if (claim == null) return RecoveryResult.NOOP;

        try {
            ReferenceRecoveryEvidence evidence = claim.analysis().getStatus() == ReferenceAnalysisStatus.COMPLETED
                    && claim.analysis().getPersistenceAckId() != null
                    ? existingEvidence(claim)
                    : historyReader.read(target.referenceAnalysisId(), target.creditEventId(), target.digest())
                    .filter(value -> validEvidence(value, target, claim.analysis().getUserId(), claim.analysis().getSourceId()))
                    .orElse(null);
            if (evidence == null) {
                complete(claim, "HARD_STOP");
                return RecoveryResult.HARD_STOP;
            }
            ReferenceIntelligenceService.ReferencePersistenceOutcome outcome =
                    referenceService.persistIndividualResultOutcome(
                            claim.analysis().getUserId(), target.referenceAnalysisId(), evidence.resultPayload(),
                            evidence.timecodes(), evidence.persistenceAckId(), evidence.thumbnailStorageKey());
            if (outcome.response().status() != ReferenceAnalysisStatus.COMPLETED) {
                complete(claim, "HARD_STOP");
                return RecoveryResult.HARD_STOP;
            }
            complete(claim, "COMPLETED");
            return RecoveryResult.COMPLETED;
        } catch (RuntimeException failure) {
            complete(claim, "HARD_STOP");
            return RecoveryResult.HARD_STOP;
        }
    }

    private Claim claim(Target target) {
        ReferenceAnalysis probe = analyses.findById(target.referenceAnalysisId()).orElse(null);
        if (probe == null) return null;
        return transactions.execute(status -> {
            // lifecycle/account -> analysis -> event; no history read while locked.
            lifecycleFence.lockActive(probe.getUserId());
            ReferenceAnalysis analysis = analyses.findByReferenceAnalysisIdAndUserIdForUpdate(
                    target.referenceAnalysisId(), probe.getUserId()).orElse(null);
            CreditEvent event = events.findByIdForUpdate(target.creditEventId()).orElse(null);
            if (analysis == null || event == null || event.getEventType() != CreditEventType.RESERVATION
                    || event.getStatus() != CreditEventStatus.RESERVED
                    || !target.referenceAnalysisId().equals(event.getReferenceId())
                    || !probe.getUserId().equals(event.getUserId())
                    || !event.getEventId().equals(target.creditEventId())) return null;
            UUID token = UUID.randomUUID();
            if (!event.claimReferenceRecovery(token, now())) return null;
            return new Claim(analysis, event.getEventId(), token);
        });
    }

    private void complete(Claim claim, String terminalState) {
        transactions.executeWithoutResult(status -> events.findByIdForUpdate(claim.eventId())
                .ifPresent(event -> event.completeReferenceRecovery(claim.token(), terminalState, now())));
    }

    private ReferenceRecoveryEvidence existingEvidence(Claim claim) {
        ReferenceAnalysis analysis = claim.analysis();
        ReferenceRecoveryEvidence evidence = new ReferenceRecoveryEvidence(analysis.getReferenceAnalysisId(), analysis.getSourceId(),
                analysis.getUserId(), claim.eventId(), properties.getReferenceRecoveryPayloadSha256(),
                analysis.getResultPayload(), analysis.getDurationSec(), analysis.getTimecodes(),
                analysis.getPersistenceAckId(), analysis.getThumbnailStorageKey());
        return validEvidence(evidence, target(), analysis.getUserId(), analysis.getSourceId()) ? evidence : null;
    }

    private boolean validEvidence(ReferenceRecoveryEvidence evidence, Target target, UUID userId, UUID sourceId) {
        return evidence != null && target.referenceAnalysisId().equals(evidence.referenceAnalysisId())
                && target.creditEventId().equals(evidence.creditEventId())
                && userId.equals(evidence.userId()) && sourceId.equals(evidence.sourceId())
                && target.digest().equalsIgnoreCase(evidence.payloadSha256())
                && evidence.persistenceAckId() != null && evidence.resultPayload() != null
                && "reference_analysis.v2".equals(evidence.resultPayload().get("schemaVersion"));
    }

    private Target target() {
        if (!properties.isReferenceRecoveryEnabled() || properties.getReferenceRecoveryMaxAttempts() != 1) return null;
        try {
            UUID referenceId = UUID.fromString(properties.getReferenceRecoveryReferenceAnalysisId());
            UUID eventId = UUID.fromString(properties.getReferenceRecoveryCreditEventId());
            String digest = properties.getReferenceRecoveryPayloadSha256();
            if (digest == null || !digest.matches("[A-Fa-f0-9]{64}")) return null;
            return new Target(referenceId, eventId, digest);
        } catch (RuntimeException invalidConfiguration) {
            return null;
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    public enum RecoveryResult { NOOP, COMPLETED, HARD_STOP }
    private record Target(UUID referenceAnalysisId, UUID creditEventId, String digest) { }
    private record Claim(ReferenceAnalysis analysis, UUID eventId, UUID token) { }
}
