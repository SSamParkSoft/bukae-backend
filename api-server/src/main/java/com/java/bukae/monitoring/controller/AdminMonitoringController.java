package com.java.bukae.monitoring.controller;

import com.java.bukae.monitoring.dto.response.MonitoringSummaryResponse;
import com.java.bukae.monitoring.service.MonitoringSummaryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/api/v1/admin/monitoring")
@RequiredArgsConstructor
public class AdminMonitoringController {

    private final MonitoringSummaryService monitoringSummaryService;

    @GetMapping("/summary")
    public ResponseEntity<MonitoringSummaryResponse> getSummary() {
        MonitoringSummaryResponse response = monitoringSummaryService.getSummary();
        log.info("관리자 모니터링 요약 조회 - overallStatus={}", response.overallStatus());
        return ResponseEntity.ok(response);
    }
}
