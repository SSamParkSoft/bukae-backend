package com.java.bukae.agent.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "agent_human_approvals", indexes = {
        @Index(name = "idx_agent_human_approvals_job_id", columnList = "jobId"),
        @Index(name = "idx_agent_human_approvals_run_id", columnList = "runId")
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AgentHumanApproval extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, columnDefinition = "uuid")
    private UUID runId;

    @Column(nullable = false, columnDefinition = "uuid")
    private UUID jobId;

    @Column(nullable = false, length = 100)
    private String approvalType;

    @Column(nullable = false)
    @Builder.Default
    private boolean required = true;

    @Column(nullable = false, length = 50)
    @Builder.Default
    private String status = "PENDING";

    @Column(columnDefinition = "TEXT")
    private String reason;

    private LocalDateTime resolvedAt;

    public static AgentHumanApproval required(UUID runId, UUID jobId, String approvalType, String reason) {
        return AgentHumanApproval.builder()
                .runId(runId)
                .jobId(jobId)
                .approvalType(approvalType)
                .required(true)
                .status("PENDING")
                .reason(reason)
                .build();
    }
}
