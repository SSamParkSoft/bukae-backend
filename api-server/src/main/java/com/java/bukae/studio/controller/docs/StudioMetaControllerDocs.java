package com.java.bukae.studio.controller.docs;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.dto.request.StudioMetaRequest;
import com.java.bukae.studio.dto.response.CreateDescriptionResponse;
import com.java.bukae.studio.dto.response.CreateHashtagsResponse;
import com.java.bukae.studio.dto.response.CreateTitleResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

/**
 * [Studio Meta API Specification]
 * 영상의 검색 최적화(SEO) 및 바이럴 성능을 높이기 위한 메타데이터 생성 기능을 제공합니다.
 */
@Tag(name = "Studio - Meta", description = "AI 기반 영상 메타데이터(제목, 설명, 태그) 생성 API")
public interface StudioMetaControllerDocs {

        @Operation(summary = "AI 영상 제목 생성", description = """
                        상품 정보와 대본을 분석하여 **클릭률(CTR)을 극대화하는 제목 5가지**를 추천합니다.
                        <br>
                        <h3>💡 참고사항</h3>
                        <ul>
                            <li><b>Latency:</b> AI 분석으로 인해 약 <b>2~5초</b> 소요될 수 있습니다.</li>
                            <li><b>Keyword:</b> 상품명과 핵심 키워드가 자연스럽게 포함되도록 최적화됩니다.</li>
                        </ul>
                        """)
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "성공"),
                        @ApiResponse(responseCode = "500", description = "AI 서비스 장애", content = @Content(schema = @Schema(hidden = true)))
        })
        ResponseEntity<CreateTitleResponse> createTitle(
                        @Parameter(hidden = true) UserPrincipal userPrincipal,
                        @Parameter(description = "제목 생성 요청 컨텍스트 (상품 정보, 대본 등)", required = true) StudioMetaRequest request);

        @Operation(summary = "AI 영상 상세설명 생성", description = """
                        유튜브 쇼츠/인스타그램 릴스 플랫폼에 최적화된 **영상 상세 설명(Description)**을 생성합니다.
                        <br>
                        <h3>💡 특징</h3>
                        <ul>
                            <li><b>SEO:</b> 검색 노출에 유리한 키워드를 자동으로 배치합니다.</li>
                            <li><b>Call To Action:</b> 구매 전환을 유도하는 문구가 포함될 수 있습니다.</li>
                        </ul>
                        """)
        @ApiResponse(responseCode = "200", description = "성공")
        ResponseEntity<CreateDescriptionResponse> createDescription(
                        @Parameter(hidden = true) UserPrincipal userPrincipal,
                        @Parameter(description = "상세설명 생성 요청 컨텍스트", required = true) StudioMetaRequest request);

        @Operation(summary = "AI 영상 해시태그 생성", description = """
                        알고리즘 노출 빈도를 높이는 **연관 키워드 기반 해시태그 10~15개**를 생성합니다.
                        <br>
                        단순 키워드 나열이 아닌, 실제 트렌딩되는 태그 위주로 추출합니다.
                        """)
        @ApiResponse(responseCode = "200", description = "성공")
        ResponseEntity<CreateHashtagsResponse> createHashtags(
                        @Parameter(hidden = true) UserPrincipal userPrincipal,
                        @Parameter(description = "해시태그 생성 요청 컨텍스트", required = true) StudioMetaRequest request);
}
