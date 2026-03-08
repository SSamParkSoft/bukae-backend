package com.java.bukae.studio.controller.docs;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.dto.request.AutoCreateScriptRequest;
import com.java.bukae.studio.dto.request.UserEditGuideRequest;
import com.java.bukae.studio.dto.request.UserEditScriptRequest;
import com.java.bukae.studio.dto.response.AutoCreateScriptResponse;
import com.java.bukae.studio.dto.response.UserEditGuideResponse;
import com.java.bukae.studio.dto.response.UserEditScriptResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.List;

@Tag(name = "Studio - Script", description = "AI 기반 쇼츠 대본 생성 및 관리 API")
public interface ScriptControllerDocs {

        @Operation(summary = "대본 생성 (Stateless)", description = """
                        사용자가 선택한 이미지(URL)와 프롬프트를 기반으로 **AI 쇼츠 대본을 생성**합니다.<br>
                        최신 트렌드를 반영한 19가지 스크립트 페르소나를 지원합니다.

                        <h3>📋 제약 조건 (Constraints)</h3>
                        <ul>
                            <li><b>영상 길이:</b> 정확히 <b>15초</b> 내외로 생성됩니다.</li>
                            <li><b>씬 구성:</b> <b>1 씬(이미지) 당 1 문장</b> 규칙을 엄격히 준수합니다.</li>
                            <li><b>호흡:</b> 각 문장은 2~3초 내에 읽을 수 있는 분량으로 최적화됩니다.</li>
                        </ul>

                        <h3>🎨 지원하는 스크립트 타입 (ShortsScriptType)</h3>
                        요청 시 `type` 필드에 아래 <b>Code</b> 값을 사용하세요.

                        | **Code** | **Type Name** | **Description & Target** |
                        |:---|:---|:---|
                        | `UNEXPECTED_TIP` | 의외로 잘 모르는 꿀템 | [정보전달] '나만 몰랐나?' 하는 심리 자극 (주부/자취생) |
                        | `MUST_BUY_ITEM` | 보이면 사야하는 꿀템 | [정보전달] 발견 즉시 구매해야 한다는 확신/희소성 강조 (알뜰족) |
                        | `WHERE_DID_YOU_BUY` | 어디서 샀어? | [리뷰형] 지인이 묻는 듯한 자연스러운 추천 (2030 인테리어) |
                        | `CELEBRITY_ITEM` | 연예인이 사용한 제품 | [연예인템] 유명인의 권위와 '손민수' 욕구 자극 (트렌드 팔로워) |
                        | `MY_STORY_REVIEW` | 저 이것 때문에 ~됐어요 | [썰푸는형] 문제 발생 → 해결의 서사 구조로 몰입감 극대화 |
                        | `HEY_EVERYONE_LOOK` | 아니 여러분 | [소개리뷰] 흥분한 '찐텐'으로 주목을 끄는 바이럴 유형 |
                        | `TREND_REPORT` | 요즘 유행이라는 | [정보전달] 뉴스/리포트 형식의 객관적 트렌드 소개 (얼리어답터) |
                        | `FOUND_IT` | 여러분 찾았어요! | [현실리뷰] 오랫동안 찾아 헤매던 해결책 발견의 기쁨 공유 |
                        | `FINALLY_FOUND` | 여러분 저 드디어 찾았어요 | [감격형] 고질적 문제 해결에 대한 감정적 호소 (유목민 소비자) |
                        | `MONOLOGUE_REVIEW` | 여러분 저 됐어요 | [혼잣말형] 독백/방백을 오가는 친구 같은 소통 (1020 브이로그) |
                        | `UNBELIEVABLE_PRICE` | 믿으시겠나요? | [권유형] 믿기 힘든 성능/가격을 제시하여 의심을 확신으로 전환 |
                        | `LOSS_AVERSION` | 이제는 ~~하면 손해 | [손해강조] 안 사면 손해라는 심리(Loss Aversion) 자극 |
                        | `COUPANG_RANK_1` | 이게 쿠팡 1등이라고? | [상품소개] 플랫폼 랭킹 1위의 비결을 검증하며 신뢰 획득 |
                        | `END_GAME_ITEM` | 결국 나와버렸다는 끝판왕 | [제품소개] 모든 단점을 상쇄하는 종결자 등장 알림 |
                        | `BRAND_SINCERITY` | ~~은 여기에 진심이라는데? | [브랜드강조] 제품에 담긴 철학/장인정신 스토리텔링 |
                        | `REGRET_LATE_BUY` | 늦게 살 수록 후회하는 제품 | [후회형] 망설임 비용(Cost of Delay)을 상기시켜 구매 유도 |
                        | `QUALITY_OF_LIFE` | 삶의 질 떡상하는 아이템 | [삶의질형] 사용 전후의 명확한 변화와 소확행 약속 |
                        | `MUST_TRY_COUPANG` | 지금 당장 쿠팡에 들어가서 | [쿠팡추천] 구체적인 행동(CTA) 지시로 즉각적 전환 유도 |
                        | `COST_EFFECTIVE_GIFT` | N만원 대 가성비 선물 | [가성비선물] 가격대별 최적의 선물 큐레이션 (2030 선물족) |

                        <h3>💡 참고사항</h3>
                        <ul>
                            <li><b>Stateless:</b> 생성 결과는 DB에 저장되지 않습니다. 확정 시 별도 저장 API를 호출해야 합니다.</li>
                            <li><b>Latency:</b> AI 모델 연산으로 인해 약 <b>3~10초</b> 소요될 수 있습니다.</li>
                        </ul>
                        """, security = @SecurityRequirement(name = "bearerAuth"))
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "대본 생성 성공 (생성된 대본 리스트 반환)", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AutoCreateScriptResponse.class))),
                        @ApiResponse(responseCode = "400", description = "잘못된 요청 (이미지 URL 누락, 프롬프트 길이 초과, 잘못된 Enum Code)", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, examples = @ExampleObject(value = "{\"code\": \"INVALID_INPUT\", \"message\": \"지원하지 않는 스크립트 타입입니다.\"}"))),
                        @ApiResponse(responseCode = "401", description = "인증 실패 (토큰 만료 혹은 누락)", content = @Content(schema = @Schema(hidden = true))),
                        @ApiResponse(responseCode = "429", description = "요청 한도 초과 (Rate Limit Exceeded)", content = @Content(schema = @Schema(hidden = true))),
                        @ApiResponse(responseCode = "500", description = "AI 서비스 연동 실패", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, examples = @ExampleObject(value = "{\"code\": \"AI_SERVICE_ERROR\", \"message\": \"AI 응답 시간이 초과되었습니다.\"}")))
        })
        ResponseEntity<List<AutoCreateScriptResponse>> generateAutoCreateScript(
                        @Parameter(hidden = true) UserPrincipal userPrincipal,
                        @RequestBody(description = "대본 생성 요청 데이터", required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AutoCreateScriptRequest.class))) AutoCreateScriptRequest request);

        @Operation(summary = "사용자 촬영 대본 생성 (1단계)", description = """
                        사용자가 직접 촬영할 영상을 위한 **맞춤형 나레이션 대본**을 우선 생성합니다.
                        """, security = @SecurityRequirement(name = "bearerAuth"))
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "대본 생성 성공", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = UserEditScriptResponse.class))),
                        @ApiResponse(responseCode = "400", description = "잘못된 요청", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, examples = @ExampleObject(value = "{\"code\": \"INVALID_INPUT\", \"message\": \"지원하지 않는 스크립트 타입입니다.\"}"))),
                        @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content(schema = @Schema(hidden = true))),
                        @ApiResponse(responseCode = "429", description = "요청 한도 초과", content = @Content(schema = @Schema(hidden = true))),
                        @ApiResponse(responseCode = "500", description = "AI 서비스 연동 실패", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, examples = @ExampleObject(value = "{\"code\": \"AI_SERVICE_ERROR\", \"message\": \"AI 응답 초과\"}")))
        })
        ResponseEntity<List<UserEditScriptResponse>> generateUserEditScriptOnly(
                        @Parameter(hidden = true) UserPrincipal userPrincipal,
                        @RequestBody(description = "1단계 대본 생성 요청", required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = UserEditScriptRequest.class))) UserEditScriptRequest request);

        @Operation(summary = "사용자 촬영 가이드 생성 (2단계)", description = """
                        1단계에서 생성된 대본을 기반으로 **촬영 지문(Action Guide)**을 덧붙여 생성합니다.
                        """, security = @SecurityRequirement(name = "bearerAuth"))
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "액션 가이드 생성 성공", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = UserEditGuideResponse.class))),
                        @ApiResponse(responseCode = "400", description = "잘못된 요청", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, examples = @ExampleObject(value = "{\"code\": \"INVALID_INPUT\", \"message\": \"잘못된 매개변수\"}"))),
                        @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content(schema = @Schema(hidden = true))),
                        @ApiResponse(responseCode = "429", description = "요청 한도 초과", content = @Content(schema = @Schema(hidden = true))),
                        @ApiResponse(responseCode = "500", description = "AI 서비스 연동 실패", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, examples = @ExampleObject(value = "{\"code\": \"AI_SERVICE_ERROR\", \"message\": \"오류\"}")))
        })
        ResponseEntity<List<UserEditGuideResponse>> generateUserEditGuide(
                        @Parameter(hidden = true) UserPrincipal userPrincipal,
                        @RequestBody(description = "2단계 촬영 가이드 요청", required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = UserEditGuideRequest.class))) UserEditGuideRequest request);
}
