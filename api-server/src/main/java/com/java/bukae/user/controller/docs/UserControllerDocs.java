package com.java.bukae.user.controller.docs;

import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

@Tag(name = "User - Account", description = "사용자 계정 정보 조회 및 프로필 관리")
public interface UserControllerDocs {

    @Operation(
            summary = "내 정보 조회 (마이페이지)",
            description = """
                    현재 로그인한 사용자의 **최신 상세 정보**를 조회합니다.
                    
                    ### 💡 API 특징
                    - **DB 동기화:** Access Token(JWT) 내부의 정보(payload)를 쓰지 않고, **실제 DB를 조회**하여 가장 최신의 닉네임, 프로필 사진 등을 반환합니다.
                    - **보안 검증:** 요청 헤더의 `Authorization: Bearer {token}`을 통해 인증된 사용자만 호출 가능합니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "조회 성공",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = UserResponse.class),
                            examples = @ExampleObject(
                                    name = "Success",
                                    summary = "정상 응답 예시",
                                    value = """
                                            {
                                              "id": 101,
                                              "email": "bukae@example.com",
                                              "nickname": "부캐마스터",
                                              "profileImageUrl": "https://s3.aws.com/bucket/profile.jpg",
                                              "role": "ROLE_USER",
                                              "createdAt": "2024-01-01T12:00:00"
                                            }
                                            """
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "인증 실패 (헤더 누락, 토큰 만료 등)",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class),
                            examples = @ExampleObject(
                                    name = "Unauthorized",
                                    value = """
                                            {
                                                "timestamp": "2024-12-17 21:00:00",
                                                "status": 401,
                                                "code": "A001",
                                                "error": "Unauthorized",
                                                "message": "유효하지 않은 토큰입니다. 다시 로그인해주세요.",
                                                "path": "/api/v1/users/me"
                                            }
                                            """
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "사용자 정보 없음 (탈퇴했거나 강제 삭제된 계정)",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class),
                            examples = @ExampleObject(
                                    name = "User Not Found",
                                    value = """
                                            {
                                                "timestamp": "2024-12-17 21:05:00",
                                                "status": 404,
                                                "code": "U001",
                                                "error": "Not Found",
                                                "message": "해당 사용자를 찾을 수 없습니다.",
                                                "path": "/api/v1/users/me"
                                            }
                                            """
                            )
                    )
            )
    })
    ResponseEntity<UserResponse> getCurrentUser(
            // Swagger UI 에서 이 파라미터 입력창을 숨김 (헤더의 토큰으로 자동 주입되므로)
            @Parameter(hidden = true)
            UserPrincipal principal
    );
}