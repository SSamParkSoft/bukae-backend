package com.java.bukae.affiliate.controller;

import com.java.bukae.affiliate.controller.docs.CoupangReportApiDocs;
import com.java.bukae.affiliate.dto.CoupangReportDto;
import com.java.bukae.affiliate.entity.CoupangReportType;
import com.java.bukae.affiliate.service.CoupangReportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * <h2>쿠팡 파트너스 리포트 컨트롤러</h2>
 * <p>
 * 비즈니스 로직은 Service로, API 명세는 Docs 인터페이스로 위임하여
 * 컨트롤러는 순수하게 엔드포인트 라우팅 역할만 수행합니다.
 * </p>
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/affiliate/coupang/reports")
@RequiredArgsConstructor
public class CoupangReportController implements CoupangReportApiDocs {

    private final CoupangReportService reportService;

    @Override
    @GetMapping("/clicks")
    public List<CoupangReportDto.Click> getClicks(@Valid @ModelAttribute CoupangReportDto.Request req) {
        log.info("🌐 [API 호출] 클릭 리포트 | 기간: {}~{}", req.getStartDate(), req.getEndDate());
        return reportService.fetch(CoupangReportType.CLICKS, req, new ParameterizedTypeReference<>() {});
    }

    @Override
    @GetMapping("/orders")
    public List<CoupangReportDto.Order> getOrders(@Valid @ModelAttribute CoupangReportDto.Request req) {
        log.info("🌐 [API 호출] 주문 리포트 | 기간: {}~{}", req.getStartDate(), req.getEndDate());
        return reportService.fetch(CoupangReportType.ORDERS, req, new ParameterizedTypeReference<>() {});
    }

    @Override
    @GetMapping("/cancels")
    public List<CoupangReportDto.Order> getCancels(@Valid @ModelAttribute CoupangReportDto.Request req) {
        log.info("🌐 [API 호출] 취소 리포트 | 기간: {}~{}", req.getStartDate(), req.getEndDate());
        return reportService.fetch(CoupangReportType.CANCELS, req, new ParameterizedTypeReference<>() {});
    }

    @Override
    @GetMapping("/commission")
    public List<CoupangReportDto.Commission> getCommission(@Valid @ModelAttribute CoupangReportDto.Request req) {
        log.info("🌐 [API 호출] 수익 요약 리포트 | 기간: {}~{}", req.getStartDate(), req.getEndDate());
        return reportService.fetch(CoupangReportType.COMMISSION, req, new ParameterizedTypeReference<>() {});
    }

    @Override
    @GetMapping("/ads/impression")
    public List<CoupangReportDto.AdsImpression> getAdsImpression(@Valid @ModelAttribute CoupangReportDto.Request req) {
        log.info("🌐 [API 호출] 광고 노출 리포트 | 기간: {}~{}", req.getStartDate(), req.getEndDate());
        return reportService.fetch(CoupangReportType.ADS_IMPRESSION, req, new ParameterizedTypeReference<>() {});
    }

    @Override
    @GetMapping("/ads/orders")
    public List<CoupangReportDto.Order> getAdsOrders(@Valid @ModelAttribute CoupangReportDto.Request req) {
        log.info("🌐 [API 호출] 광고 주문 리포트 | 기간: {}~{}", req.getStartDate(), req.getEndDate());
        return reportService.fetch(CoupangReportType.ADS_ORDERS, req, new ParameterizedTypeReference<>() {});
    }

    @Override
    @GetMapping("/ads/cancels")
    public List<CoupangReportDto.Order> getAdsCancels(@Valid @ModelAttribute CoupangReportDto.Request req) {
        log.info("🌐 [API 호출] 광고 취소 리포트 | 기간: {}~{}", req.getStartDate(), req.getEndDate());
        return reportService.fetch(CoupangReportType.ADS_CANCELS, req, new ParameterizedTypeReference<>() {});
    }

    @Override
    @GetMapping("/ads/performance")
    public List<CoupangReportDto.AdsPerformance> getAdsPerformance(@Valid @ModelAttribute CoupangReportDto.Request req) {
        log.info("🌐 [API 호출] 광고 성능 리포트 | 기간: {}~{}", req.getStartDate(), req.getEndDate());
        return reportService.fetch(CoupangReportType.ADS_PERFORMANCE, req, new ParameterizedTypeReference<>() {});
    }

    @Override
    @GetMapping("/ads/commission")
    public List<CoupangReportDto.Commission> getAdsCommission(@Valid @ModelAttribute CoupangReportDto.Request req) {
        log.info("🌐 [API 호출] 광고 수익 요약 리포트 | 기간: {}~{}", req.getStartDate(), req.getEndDate());
        return reportService.fetch(CoupangReportType.ADS_COMMISSION, req, new ParameterizedTypeReference<>() {});
    }
}