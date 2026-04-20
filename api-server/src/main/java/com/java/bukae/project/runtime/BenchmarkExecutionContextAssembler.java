package com.java.bukae.project.runtime;

import com.java.bukae.project.dto.internal.response.BenchmarkExecutionContextResponse;
import com.java.bukae.project.entity.BenchmarkSubmission;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class BenchmarkExecutionContextAssembler {

    public BenchmarkExecutionContextResponse assemble(UUID projectId, BenchmarkSubmission submission) {
        return new BenchmarkExecutionContextResponse(
                projectId,
                submission.getBenchmarkSubmissionId(),
                submission.getSourceUrl(),
                submission.getNormalizedSourceUrl(),
                submission.getPlatformType() != null ? submission.getPlatformType().name() : "OTHER"
        );
    }
}
