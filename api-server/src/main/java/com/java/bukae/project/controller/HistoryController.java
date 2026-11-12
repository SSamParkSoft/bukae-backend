package com.java.bukae.project.controller;

import com.java.bukae.project.controller.docs.HistoryControllerDocs;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.dto.response.CombinedHistoryPageResponse;
import com.java.bukae.project.entity.HistoryItemType;
import com.java.bukae.project.service.HistoryService;
import com.java.bukae.security.principal.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/history")
@RequiredArgsConstructor
public class HistoryController implements HistoryControllerDocs {

    private final HistoryService historyService;

    @GetMapping
    @Override
    public ResponseEntity<CombinedHistoryPageResponse> getHistory(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "5") int size,
            @RequestParam(required = false) ProjectHistoryPlatform platform,
            @RequestParam(defaultValue = "NEWEST") ProjectHistorySort sort,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) HistoryItemType itemType,
            @RequestParam(defaultValue = "false") boolean includeMetadata,
            @RequestParam(required = false) String errorContract
    ) {
        return ResponseEntity.ok(com.java.bukae.project.dto.response.ReferenceFailurePublicMapper.isV2(errorContract)
                ? historyService.getHistory(principal.getId(), platform, sort, categoryId, itemType, includeMetadata, page, size, true)
                : historyService.getHistory(principal.getId(), platform, sort, categoryId, itemType, includeMetadata, page, size));
    }
}
