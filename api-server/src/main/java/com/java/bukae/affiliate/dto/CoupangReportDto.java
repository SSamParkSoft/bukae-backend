package com.java.bukae.affiliate.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

import java.util.List;

@Schema(description = "쿠팡 파트너스 리포트 통합 응답 규격")
public class CoupangReportDto {

    @Getter @Setter @ToString
    @Schema(description = "리포트 조회 요청 파라미터")
    public static class Request {
        @Schema(description = "조회 시작일 (YYYYMMDD 형식). 데이터는 익일 15:00경 확정되므로 조회 시점에 따라 미집계 데이터가 있을 수 있음", example = "20251201")
        @NotBlank(message = "시작일은 필수입니다.")
        @Pattern(regexp = "\\d{8}", message = "날짜 형식은 YYYYMMDD 여야 합니다.")
        private String startDate;

        @Schema(description = "조회 종료일 (YYYYMMDD 형식). 시작일로부터 최대 30일 이내의 기간만 조회 가능 (쿠팡 API 제약 사항)", example = "20251230")
        @NotBlank(message = "종료일은 필수입니다.")
        @Pattern(regexp = "\\d{8}", message = "날짜 형식은 YYYYMMDD 여야 합니다.")
        private String endDate;

        @Schema(description = "사용자 정의 서브 식별자. 특정 광고 매체나 채널별 성과를 구분하기 위한 필드", example = "blog_sidebar_01")
        private String subId;

        @Schema(description = "데이터 페이징 번호 (0부터 시작). 결과값이 많을 경우 순차적으로 호출 필요", example = "0")
        private Integer page = 0;
    }

    @Getter @Setter
    @Schema(description = "쿠팡 파트너스 공통 응답 래퍼")
    public static class ResponseWrapper<T> {
        @Schema(description = "비즈니스 결과 코드. '0'인 경우에만 정상이며 나머지는 에러로 처리", example = "0")
        private String rCode;

        @Schema(description = "결과 메시지. 성공 시 'OK', 실패 시 구체적인 사유 반환", example = "OK")
        private String rMessage;

        @Schema(description = "API 호출 결과 데이터 리스트. 결과가 없으면 빈 배열([]) 반환")
        private List<T> data;
    }

    @Getter @Setter
    public abstract static class BaseReport {
        @Schema(description = "실적 발생 또는 조회 대상 날짜 (YYYYMMDD)", example = "20251230")
        private String date;

        @Schema(description = "쿠팡 파트너스 고유 트래킹 코드 (AF로 시작하는 본인 식별 코드)")
        private String trackingCode;

        @Schema(description = "실적 발생 시 사용된 서브 아이디 (필터링 조건과 동일)")
        private String subId;
    }

    @Getter @Setter
    @Schema(description = "상품 클릭 성과 상세 데이터")
    public static class Click extends BaseReport {
        @Schema(description = "추가 트래킹 태그 (Coupang 파라미터)")
        private String addtag;

        @Schema(description = "커스텀 트래킹 태그 (Coupang 파라미터)")
        private String ctag;

        @Schema(description = "유니크 클릭 횟수 (동일인 중복 클릭 제외)")
        private Integer click;
    }

    @Getter @Setter
    @Schema(description = "주문 및 취소 상세 데이터 (전환 실적)")
    public static class Order extends BaseReport {
        @Schema(description = "추가 트래킹 태그")
        private String addtag;

        @Schema(description = "커스텀 트래킹 태그")
        private String ctag;

        @Schema(description = "쿠팡 내부 주문 고유 번호")
        private Long orderId;

        @Schema(description = "판매된 상품의 고유 ID")
        private Long productId;

        @Schema(description = "주문된 상품 명칭")
        private String productName;

        @Schema(description = "주문 수량")
        private Integer quantity;

        @Schema(description = "총 주문 금액 (GMV, Gross Merchandise Value). 취소 시 마이너스(-) 처리될 수 있음", example = "59000")
        private Long gmv;

        @Schema(description = "수익 배분율 (예: 0.03 = 3%). 카테고리별 정책에 따라 상이함", example = "0.03")
        private Double commissionRate;

        @Schema(description = "최종 확정 수익금 (gmv * commissionRate)", example = "1770")
        private Long commission;

        @Schema(description = "상품의 대분류 카테고리 명칭")
        private String categoryName;

        @Schema(description = "취소 리포트의 경우, 원래 주문이 발생했던 날짜 (YYYYMMDD)")
        private String orderDate;
    }

    @Getter @Setter
    @Schema(description = "일별 실적 요약 및 정산 데이터")
    public static class Commission extends BaseReport {
        @Schema(description = "해당 일자의 총 확정 수익금 합계")
        private Long commission;

        @Schema(description = "해당 일자의 총 클릭 수")
        private Integer click;

        @Schema(description = "해당 일자의 총 주문 건수")
        private Integer order;

        @Schema(description = "해당 일자의 총 취소 건수")
        private Integer cancel;

        @Schema(description = "해당 일자의 총 매출액 (GMV)")
        private Long gmv;
    }

    @Getter @Setter
    @Schema(description = "다이나믹 배너 등 광고 노출 지표")
    public static class AdsImpression extends BaseReport {
        @Schema(description = "노출 발생 시간 (00~23)", example = "14")
        private String hour;

        @Schema(description = "광고가 노출된 페이지 식별자")
        private String pageId;

        @Schema(description = "광고 위젯 고유 ID")
        private Long widgetId;

        @Schema(description = "위젯 호출 시도 횟수")
        private Integer request;

        @Schema(description = "위젯 호출 성공(응답) 횟수")
        private Integer response;

        @Schema(description = "실제 사용자 화면에 노출된 횟수")
        private Integer impression;

        @Schema(description = "광고 배너를 통한 클릭 횟수")
        private Integer click;
    }

    @Getter @Setter
    @Schema(description = "광고 지표 효율 분석 데이터")
    public static class AdsPerformance extends BaseReport {
        @Schema(description = "광고가 배치된 페이지 식별자")
        private String pageId;

        @Schema(description = "1,000회 노출당 예상 수익 (Effective Cost Per Mille)", example = "450.5")
        private Double ecpm;
    }
}