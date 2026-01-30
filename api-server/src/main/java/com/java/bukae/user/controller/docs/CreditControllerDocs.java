package com.java.bukae.user.controller.docs;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.credit.CreditHistoryResponse;
import com.java.bukae.user.dto.credit.CreditResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;

import java.time.LocalDateTime;

@Tag(name = "User - Wallet", description = "사용자 크레딧(포인트) 및 결제 내역 관리")
public interface CreditControllerDocs {

    @Operation(summary = "내 크레딧 잔액 조회", description = """
            현재 사용자가 보유하고 있는 **가용 크레딧(Available Credit)** 총액을 실시간으로 조회합니다.
            <br>
            이 크레딧은 영상 생성, 스튜디오 기능 사용 등에 차감됩니다.
            <p>
            <b>[기술적 특징]</b>
            <ul>
                <li><b>동시성 제어:</b> 낙관적 락(Optimistic Lock)을 사용하여 높은 처리량을 보장합니다.</li>
                <li><b>일관성:</b> 스냅샷 격리 수준(Snapshot Isolation)과 유사하게 커밋된 최신 데이터를 보장합니다.</li>
            </ul>
            </p>
            """)
    ResponseEntity<CreditResponse> getMyBalance(
            @Parameter(hidden = true) UserPrincipal principal);

    @Operation(summary = "크레딧 변동 내역 조회", description = """
            크레딧 충전, 사용, 환불 등의 **상세 입출금 내역**을 조회합니다.
            <br>
            <h3>🔍 조회 필터링</h3>
            <ul>
                <li><b>범위(Since):</b> `from` 파라미터로 특정 시점 이후의 내역만 조회 가능합니다.</li>
                <li><b>기본값:</b> 날짜 미입력 시 **최근 3개월** 내역이 반환됩니다.</li>
                <li><b>정렬:</b> 기본적으로 **최신순(DESC)**으로 정렬됩니다.</li>
            </ul>
            <p>
            <b>[환불 정책]</b><br>
            영상 생성 실패 등 시스템 오류로 인한 크레딧 차감분은 `REFUND` 타입으로 자동 환급되며,
            이 API를 통해 즉시 확인 가능합니다.
            </p>
            """)
    ResponseEntity<Page<CreditHistoryResponse>> getMyCreditHistory(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "페이지 정보 (size, sort 등)") Pageable pageable,
            @Parameter(description = "조회 시작 일시 (yyyy-MM-dd'T'HH:mm:ss)", example = "2024-01-01T00:00:00") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from);
}
