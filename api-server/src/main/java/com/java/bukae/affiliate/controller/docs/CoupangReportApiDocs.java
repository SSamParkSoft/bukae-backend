package com.java.bukae.affiliate.controller.docs;

import com.java.bukae.affiliate.dto.CoupangReportDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.List;

/**
 * <h2>쿠팡 파트너스 리포트 API 명세서</h2>
 * <p>
 * 프론트엔드 참고사항:
 * 1. <b>데이터 갱신 시점:</b> 쿠팡 실적 데이터는 매일 15:00 이후에 전일 데이터가 최종 확정됩니다. 그 전까지는 실시간 지표가 부정확할 수 있습니다.
 * 2. <b>조회 기간 제한:</b> 모든 API는 최대 30일 이내의 기간만 조회가 가능합니다. 30일 초과 시 400 에러가 반환됩니다.
 * 3. <b>페이징:</b> 기본 페이지 사이즈는 쿠팡 내부 정책에 따르며, page 파라미터로 제어합니다.
 * </p>
 */
@Tag(name = "Coupang Report", description = "쿠팡 파트너스 실적 데이터 제공 API (클릭, 주문, 수익, 광고성과)")
public interface CoupangReportApiDocs {

    @Operation(
            summary = "일별 클릭 리포트 조회",
            description = "특정 기간 동안 발생한 상품 클릭 수와 채널(SubId)별 성과를 조회합니다. 트래킹 코드별 유입 분석에 사용하세요."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공"),
            @ApiResponse(responseCode = "400", description = "날짜 형식 오류 또는 30일 초과 조회", content = @Content(schema = @Schema(hidden = true)))
    })
    List<CoupangReportDto.Click> getClicks(@Parameter(description = "조회 조건 (시작일, 종료일, SubId 등)") @ModelAttribute CoupangReportDto.Request req);

    @Operation(
            summary = "일별 주문 리포트 조회",
            description = "확정된 주문 내역, 구매 수량, 매출액(GMV), 예상 수익금액을 조회합니다. 취소되지 않은 정상 주문만 집계됩니다."
    )
    List<CoupangReportDto.Order> getOrders(@ModelAttribute CoupangReportDto.Request req);

    @Operation(
            summary = "일별 취소 리포트 조회",
            description = "주문 후 취소 또는 반품된 내역을 조회합니다. 취소된 시점의 실적 차감 데이터를 확인하는 용도입니다."
    )
    List<CoupangReportDto.Order> getCancels(@ModelAttribute CoupangReportDto.Request req);

    @Operation(
            summary = "수익 요약(정산) 리포트 조회",
            description = "특정 기간의 클릭, 주문, 취소 건수를 통합하여 총 예상 수익금을 요약해서 보여줍니다. 대시보드 메인 지표용입니다."
    )
    List<CoupangReportDto.Commission> getCommission(@ModelAttribute CoupangReportDto.Request req);

    @Operation(
            summary = "광고 배너 노출 리포트 조회",
            description = "다이나믹 배너 등 광고 위젯의 시간대별/페이지별 노출수(Impression)와 응답 성공률을 조회합니다."
    )
    List<CoupangReportDto.AdsImpression> getAdsImpression(@ModelAttribute CoupangReportDto.Request req);

    @Operation(
            summary = "광고 배너 주문 리포트 조회",
            description = "일반 링크가 아닌 '광고 위젯(배너)'을 통해 발생한 주문 내역만 필터링하여 조회합니다."
    )
    List<CoupangReportDto.Order> getAdsOrders(@ModelAttribute CoupangReportDto.Request req);

    @Operation(
            summary = "광고 배너 취소 리포트 조회",
            description = "광고 위젯(배너)을 통해 발생했다가 취소/반품된 내역을 조회합니다."
    )
    List<CoupangReportDto.Order> getAdsCancels(@ModelAttribute CoupangReportDto.Request req);

    @Operation(
            summary = "광고 배너 효율(eCPM) 리포트 조회",
            description = "광고 위젯별 eCPM(1,000회 노출당 수익) 지표를 제공합니다. 어떤 페이지의 배너가 효율적인지 분석할 때 사용합니다."
    )
    List<CoupangReportDto.AdsPerformance> getAdsPerformance(@ModelAttribute CoupangReportDto.Request req);

    @Operation(
            summary = "광고 배너 수익 요약 리포트 조회",
            description = "광고 위젯을 통해 발생한 수익금 합계 및 요약 데이터를 조회합니다."
    )
    List<CoupangReportDto.Commission> getAdsCommission(@ModelAttribute CoupangReportDto.Request req);
}