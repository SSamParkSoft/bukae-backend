package com.java.bukae.project.service;

import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.repository.GenerationViewRepository;
import com.java.bukae.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectHistoryService {

    private final ProjectRepository projectRepository;
    private final GenerationViewRepository generationViewRepository;

    public List<ProjectHistoryItemResponse> getCompletedHistory(UUID userId) {
        return projectRepository.findTop20ByUserIdAndStatusOrderByUpdatedAtDesc(userId, ProjectStatus.COMPLETED)
                .stream()
                .map(this::toHistoryItem)
                .filter(item -> item.generationRequestId() != null)
                .toList();
    }

    private ProjectHistoryItemResponse toHistoryItem(Project project) {
        GenerationView generationView = generationViewRepository.findById(project.getProjectId()).orElse(null);
        return new ProjectHistoryItemResponse(
                project.getProjectId(),
                project.getTitle(),
                project.getBenchmarkUrl(),
                generationView != null ? generationView.getGenerationRequestId() : null,
                generationView != null && generationView.getGenerationStatus() != null
                        ? generationView.getGenerationStatus().name()
                        : null,
                project.getCreatedAt(),
                project.getUpdatedAt()
        );
    }
}
