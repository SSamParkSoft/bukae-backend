package com.java.bukae.monitoring.controller;

import com.java.bukae.monitoring.dto.response.AdminFailureInvestigationResponse;
import com.java.bukae.monitoring.dto.response.MonitoringSummaryResponse;
import com.java.bukae.monitoring.service.AdminFailureInvestigationService;
import com.java.bukae.monitoring.service.MonitoringSummaryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/admin/monitoring")
@RequiredArgsConstructor
public class AdminMonitoringController {

    private final MonitoringSummaryService monitoringSummaryService;
    private final AdminFailureInvestigationService failureInvestigationService;

    @GetMapping("/summary")
    public ResponseEntity<MonitoringSummaryResponse> getSummary() {
        MonitoringSummaryResponse response = monitoringSummaryService.getSummary();
        log.info("관리자 모니터링 요약 조회 - overallStatus={}", response.overallStatus());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/investigations")
    public ResponseEntity<?> investigateByEmail(@RequestParam String email) {
        try {
            AdminFailureInvestigationResponse response = failureInvestigationService.investigateByEmail(email);
            log.info("관리자 실패 조사 조회 - email={} project_count={}", email, response.projects().size());
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", exception.getMessage()));
        }
    }
}
