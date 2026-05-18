package com.java.bukae.project.controller.docs;

import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.project.dto.request.RequestPlanningRefreshRequest;
import com.java.bukae.project.dto.request.SubmitPlanningMessageRequest;
import com.java.bukae.project.dto.response.PlanningResponse;
import com.java.bukae.security.principal.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.UUID;

@Tag(name = "Project - Planning", description = "Project AI 기획 PT1/PT2 인터뷰, finalize, planning 상태 조회 API")
public interface ProjectPlanningControllerDocs {

    @Operation(summary = "Planning 상태 조회", description = """
            프로젝트의 최신 planning projection을 조회합니다.

            **프론트 연동 기준**
            - `POST /planning/messages` 직후에는 pending 응답이 내려올 수 있으므로 이 API를 polling 기준으로 사용합니다.
            - PT1/PT2 질문은 `clarifyingQuestions`를 렌더링합니다. PT2는 항상 `clarifyingQuestions[0]`만 사용합니다.
            - PT2 finalize 버튼은 `clarifyingQuestions`가 비어 있고 `planningSurface.ready_to_finalize=true`
              또는 `planningArtifacts.ready_to_finalize=true`일 때 노출합니다.
            - `readyForApproval=true`이면 상세 최종 기획안은 `GET /briefs`에서 조회합니다. MVP에서는 사용자 승인 화면 없이 내부 승인 후 generation으로 이동합니다.
            - `messages`에는 control message가 포함될 수 있으므로 채팅 UI는 `slot_answer`, `planning_workspace_entered`,
              `finalize_planning`, `refresh_request`, `system_summary`, `planning_summary`, `candidate_angles`를 숨깁니다.
            - PT2 assistant 질문 이력은 `messageType=clarifying_question`으로 누적되며, 채팅 transcript에 노출합니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "planning projection 조회 성공", content = @Content(schema = @Schema(implementation = PlanningResponse.class))),
            @ApiResponse(responseCode = "400", description = "intake 전이거나 현재 단계에서 planning 불가", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트를 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<PlanningResponse> getPlanning(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId
    );

    @Operation(summary = "Planning 메시지 제출", description = """
            PT1 답변, PT2 자유 답변, workspace 진입 이벤트, 최종 브리프 생성 요청을 모두 planning message로 제출합니다.

            **messageType 계약**
            - `slot_answer`: PT1 질문 카드/폼 응답. `payload.answer_source=planning_pt1`, `payload.slot_key` 필요.
            - `planning_workspace_entered`: PT2 화면 진입 이벤트. heavy planning을 실행하지 않습니다.
            - `free_text` 또는 `revision_note`: PT2 detail-gap 답변 또는 브리프 수정 메모.
            - `finalize_planning`: PT1/PT2 수집 정보를 바탕으로 승인 가능한 브리프와 generation blueprint를 생성합니다.

            **응답 처리**
            - 이 API는 비동기 workflow signal을 큐잉한 뒤 pending `PlanningResponse`를 반환할 수 있습니다.
            - 다음 질문/브리프 완료 여부는 `GET /planning` polling 결과를 기준으로 판단합니다.
            - 중복 `finalize_planning`은 backend가 기존 finalize projection을 반환하거나 pending 상태로 수렴시킵니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "planning message 저장 및 workflow signal 큐잉 성공", content = @Content(schema = @Schema(implementation = PlanningResponse.class))),
            @ApiResponse(responseCode = "400", description = "요청 payload 오류 또는 현재 단계에서 planning 불가", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트를 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<PlanningResponse> submitPlanningMessage(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId,
            @RequestBody
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "planning message payload. messageType에 따라 payload 필수 key가 달라진다.",
                    required = true,
                    content = @Content(schema = @Schema(implementation = SubmitPlanningMessageRequest.class), examples = {
                            @ExampleObject(name = "PT1 slot answer", value = """
                                    {
                                      "message": "청소 시간이 부족한 1인가구",
                                      "messageType": "slot_answer",
                                      "payload": {
                                        "answer_source": "planning_pt1",
                                        "question_id": "q_target_audience",
                                        "slot_key": "target_audience",
                                        "selected_option_id": "a",
                                        "selected_option_label": "청소 시간이 부족한 1인가구",
                                        "selected_option_value": "청소 시간이 부족한 1인가구"
                                      }
                                    }
                                    """),
                            @ExampleObject(name = "PT1 form answer", value = """
                                    {
                                      "message": "예산은 50만원이고 촬영 장소는 사무실입니다.",
                                      "messageType": "slot_answer",
                                      "payload": {
                                        "answer_source": "planning_pt1",
                                        "question_id": "q_constraints",
                                        "slot_key": "constraints",
                                        "field_values": {
                                          "budget": "50만원",
                                          "location": "사무실"
                                        }
                                      }
                                    }
                                    """),
                            @ExampleObject(name = "PT2 workspace entered", value = """
                                    {
                                      "message": "AI 기획 pt.1 질문 답변을 마치고 pt.2 대화 단계로 진입합니다.",
                                      "messageType": "planning_workspace_entered",
                                      "payload": {
                                        "event_type": "planning_workspace_entered",
                                        "answer_source": "planning_pt1",
                                        "planning_session_id": "550e8400-e29b-41d4-a716-446655440000",
                                        "answered_question_ids": ["q_core_subject"],
                                        "answered_count": 8,
                                        "selected_angle_id": null
                                      }
                                    }
                                    """),
                            @ExampleObject(name = "PT2 answer", value = """
                                    {
                                      "message": "반려동물 털 흡입 전후 장면을 촬영할 수 있어요.",
                                      "messageType": "free_text",
                                      "payload": {
                                        "event_type": "pt2_answer",
                                        "answer_source": "planning_pt2",
                                        "planning_session_id": "550e8400-e29b-41d4-a716-446655440000",
                                        "question_id": "q_proof_source",
                                        "slot_key": "proof_source"
                                      }
                                    }
                                    """),
                            @ExampleObject(name = "Finalize planning", value = """
                                    {
                                      "message": "수집된 PT1/PT2 정보를 바탕으로 최종 기획안 생성을 시작합니다.",
                                      "messageType": "finalize_planning",
                                      "payload": {
                                        "event_type": "finalize_planning",
                                        "planning_session_id": "550e8400-e29b-41d4-a716-446655440000"
                                      }
                                    }
                                    """)
                    })
            )
            SubmitPlanningMessageRequest request
    );

    @Operation(summary = "Planning 옵션 새로고침", description = """
            기존 planning 방향을 새로 받고 싶을 때 사용합니다.

            내부적으로는 `refresh_request` planning message로 저장되고 workflow signal로 전달됩니다.
            응답은 pending일 수 있으므로 새 후보/질문은 `GET /planning` polling으로 확인합니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "refresh 요청 큐잉 성공", content = @Content(schema = @Schema(implementation = PlanningResponse.class))),
            @ApiResponse(responseCode = "400", description = "refresh mode 오류 또는 현재 단계에서 planning 불가", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트를 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<PlanningResponse> refreshPlanningOptions(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId,
            @RequestBody @Parameter(description = "refresh mode payload", required = true) RequestPlanningRefreshRequest request
    );

    @Operation(summary = "Planning 실패 재시도", description = """
            retryable planning failure 상태에서 PT1/planning 초기화를 다시 시도합니다.

            **프론트 연동 기준**
            - `GET /planning` 응답의 `failure.retryable=true`이고 `failure.source=planning`일 때 재시도 버튼이 이 API를 호출합니다.
            - backend는 최신 intake 제출값을 재사용해 workflow signal을 다시 큐잉합니다.
            - 응답은 pending `PlanningResponse`이며, 이후 `GET /planning` polling으로 새 질문/실패/완료 상태를 확인합니다.
            - non-retryable failure 또는 planning 단계가 아닌 실패에서는 400을 반환합니다.
            """, security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "planning 재시도 큐잉 성공", content = @Content(schema = @Schema(implementation = PlanningResponse.class))),
            @ApiResponse(responseCode = "400", description = "retryable planning failure 상태가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "프로젝트 소유자가 아님", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "프로젝트를 찾을 수 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<PlanningResponse> retryPlanning(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "Project UUID", required = true) @PathVariable UUID projectId
    );
}
