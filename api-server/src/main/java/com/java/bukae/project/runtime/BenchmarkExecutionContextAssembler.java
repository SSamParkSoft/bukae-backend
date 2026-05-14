package com.java.bukae.project.runtime;

import com.java.bukae.project.dto.internal.response.BenchmarkExecutionContextResponse;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.Project;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class BenchmarkExecutionContextAssembler {

    public BenchmarkExecutionContextResponse assemble(Project project, BenchmarkSubmission submission) {
        return new BenchmarkExecutionContextResponse(
                project.getProjectId(),
                project.getUserId(),
                submission.getBenchmarkSubmissionId(),
                submission.getSourceUrl(),
                submission.getNormalizedSourceUrl(),
                submission.getPlatformType() != null ? submission.getPlatformType().name() : "OTHER"
        );
    }
}
