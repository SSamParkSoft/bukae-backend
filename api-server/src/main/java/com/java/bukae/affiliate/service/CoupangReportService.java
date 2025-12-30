package com.java.bukae.affiliate.service;

import com.java.bukae.affiliate.dto.CoupangReportDto;
import com.java.bukae.affiliate.entity.CoupangReportType;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.external.coupang.CoupangClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * <h2>쿠팡 파트너스 리포트 비즈니스 로직</h2>
 * <p>
 * 인프라 계층(CoupangClient)을 통해 가져온 원천 데이터를 검증하고 도메인에 맞게 반환합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CoupangReportService {

    private final CoupangClient coupangClient;
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final LocalDate COUPANG_MIN_DATE = LocalDate.of(2018, 11, 1);

    /**
     * <h2>리포트 데이터 인출 (Fetch)</h2>
     * <p>
     * 컨트롤러로부터 요청을 받아 유효성 검사 후 클라이언트를 호출합니다.
     * 제네릭을 사용하여 코드 중복을 제거하되, 타입 안정성을 보장합니다.
     * </p>
     */
    public <T> List<T> fetch(
            CoupangReportType type,
            CoupangReportDto.Request request,
            ParameterizedTypeReference<CoupangReportDto.ResponseWrapper<T>> typeRef) {

        // 1. 사전 검증: 무의미한 네트워크 비용(API Quota) 낭비를 막기 위해 서비스에서 먼저 차단합니다.
        validateReportRequest(request);

        log.info("📊 [리포트 조회 시작] 유형: {} | 기간: {} ~ {} | 페이지: {}",
                type.name(), request.getStartDate(), request.getEndDate(), request.getPage());

        // 2. 외부 API 호출: Client 내부에서 이미 rCode 검증 및 예외 처리가 완료된 상태로 넘어옵니다.
        CoupangReportDto.ResponseWrapper<T> response = coupangClient.fetchReport(type, request, typeRef);

        // 3. 데이터 반환: 리스트가 비어있는 것은 에러가 아니라 실적이 없는 것이므로 빈 리스트를 반환합니다.
        List<T> data = response.getData();
        log.info("✅ [리포트 조회 완료] 유형: {} | 결과 건수: {}건", type.name(), (data != null ? data.size() : 0));

        return data != null ? data : List.of();
    }

    /**
     * <h2>쿠팡 정책 기반 유효성 검사</h2>
     * <p>
     * 실무 팁: 외부 API의 제약 조건(30일 제한 등)을 모르면 400 에러를 받고 원인 파악에 시간을 허비하게 됩니다.
     * 이를 코드 레벨에서 명시적으로 관리하여 개발자의 실수를 방지합니다.
     * </p>
     */
    private void validateReportRequest(CoupangReportDto.Request request) {
        try {
            LocalDate start = LocalDate.parse(request.getStartDate(), DATE_FORMATTER);
            LocalDate end = LocalDate.parse(request.getEndDate(), DATE_FORMATTER);

            // [규칙 1] 쿠팡 서비스 시작일 이전 데이터 조회 불가
            if (start.isBefore(COUPANG_MIN_DATE)) {
                log.warn("⚠️ [검증 실패] 요청 시작일이 시스템 최소 허용일({})보다 빠름", COUPANG_MIN_DATE);
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "2018년 11월 1일 이후 데이터만 조회 가능합니다.");
            }

            // [규칙 2] 시작일이 종료일보다 뒤에 있는 역전 현상 방지
            if (end.isBefore(start)) {
                log.warn("⚠️ [검증 실패] 종료일이 시작일보다 빠름 (Start: {}, End: {})", start, end);
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "종료일은 시작일보다 이후여야 합니다.");
            }

            // [규칙 3] 쿠팡 API 부하 방지를 위한 최대 30일 제한 (실무에서 가장 많이 발생하는 위반 사례)
            long diffDays = ChronoUnit.DAYS.between(start, end);
            if (diffDays > 30) {
                log.warn("⚠️ [검증 실패] 조회 기간 초과: {}일 (최대 30일 허용)", diffDays);
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "한 번에 최대 30일까지만 조회가 가능합니다.");
            }

        } catch (DateTimeParseException e) {
            log.error("❌ [날짜 파싱 에러] 입력값: {}, {}", request.getStartDate(), request.getEndDate());
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "날짜 형식이 올바르지 않습니다. (yyyyMMdd)");
        }
    }
}