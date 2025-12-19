package com.java.bukae.studio.controller.docs;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.dto.ScriptRequest;
import com.java.bukae.studio.dto.ScriptResponse;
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

    @Operation(
            summary = "대본 생성 (Stateless)",
            description = """
                    사용자가 선택한 이미지(URL)와 프롬프트를 기반으로 **AI 쇼츠 대본을 생성**합니다.<br>
                    
                    <h3>💡 참고사항</h3>
                    <ul>
                        <li><b>Stateless:</b> 생성 결과는 DB에 저장되지 않습니다. 확정 시 별도 저장 API를 호출해야 합니다.</li>
                        <li><b>Latency:</b> AI 모델 연산으로 인해 약 <b>3~10초</b> 정도 소요될 수 있습니다.</li>
                        <li><b>Cost:</b> 호출 당 AI 토큰이 소모되므로, 과도한 호출 시 429(Too Many Requests) 에러가 발생할 수 있습니다.</li>
                    </ul>
                    """,
            security = @SecurityRequirement(name = "bearerAuth")
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "대본 생성 성공 (생성된 대본 리스트 반환)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ScriptResponse.class))
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "잘못된 요청 (이미지 URL 누락, 프롬프트 길이 초과 등)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            examples = @ExampleObject(value = "{\"code\": \"INVALID_INPUT\", \"message\": \"최소 1장 이상의 이미지가 필요합니다.\"}")
                    )
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "인증 실패 (토큰 만료 혹은 누락)",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "500",
                    description = "AI 서비스 연동 실패 (OpenAI Timeout 등)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            examples = @ExampleObject(value = "{\"code\": \"AI_SERVICE_ERROR\", \"message\": \"AI 응답 시간이 초과되었습니다.\"}")
                    )
            )
    })
    ResponseEntity<List<ScriptResponse>> generateScript(
            @Parameter(hidden = true) UserPrincipal userPrincipal,
            @RequestBody(
                    description = "대본 생성 요청 데이터 (이미지 목록, 톤앤매너 등)",
                    required = true,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ScriptRequest.class)
                    )
            )
            ScriptRequest request
    );
}