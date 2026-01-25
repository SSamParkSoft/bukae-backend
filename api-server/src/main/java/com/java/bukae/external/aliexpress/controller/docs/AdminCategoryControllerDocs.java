package com.java.bukae.external.aliexpress.controller.docs;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

@Tag(name = "Admin - AliExpress", description = "알리익스프레스 카테고리 관리/보정 (Admin)")
public interface AdminCategoryControllerDocs {

    @Operation(summary = "카테고리 데이터 종합 강화 (Batch)", description = """
            데이터베이스에 저장된 카테고리 데이터를 기반으로 부족한 메타데이터를 AI로 생성/보강합니다.
            <br>
            <h3>🚀 수행 작업</h3>
            <ul>
                <li><b>한국어 번역:</b> 카테고리명이 영문만 있는 경우 한국어로 번역합니다.</li>
                <li><b>메타데이터 생성:</b> 카테고리 설명, 검색 예시가 없는 경우 생성합니다.</li>
                <li><b>벡터 임베딩:</b> 시맨틱 검색을 위한 벡터값이 없거나 구버전 모델인 경우 재생성합니다.</li>
            </ul>
            <br>
            ⚠️ <b>주의:</b> 이 작업은 Gemini API를 대량으로 호출하며 시간이 오래 걸리므로 <b>비동기 백그라운드 스레드</b>에서 실행됩니다.
            """)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "배치 작업 시작 성공"),
            @ApiResponse(responseCode = "500", description = "서버 내부 오류")
    })
    ResponseEntity<String> generateDescriptions();
}
