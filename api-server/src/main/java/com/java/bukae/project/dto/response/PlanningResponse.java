package com.java.bukae.project.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Schema(description = "Project planning 화면 응답. PT1/PT2 질문, 상태, transcript, failure surface를 포함한다.")
public record PlanningResponse(
        @Schema(description = "Project UUID")
        UUID projectId,
        @Schema(description = "최신 planning session UUID. 아직 세션이 없으면 null일 수 있다.")
        UUID planningSessionId,
        @Schema(description = "Planning 처리 상태", example = "WAITING_FOR_USER", allowableValues = {
                "NOT_STARTED", "DRAFTING", "WAITING_FOR_USER", "REVISING", "READY_FOR_APPROVAL", "APPROVED", "CANCELLED", "FAILED"
        })
        String planningStatus,
        @Schema(description = "Planning mode. PT1 fast, PT2 revise, finalize 등을 구분한다.", example = "revise")
        String planningMode,
        @Schema(description = "화면 상단/로딩 상태에 표시할 최신 요약")
        String latestSummary,
        @Schema(description = "기획 방향 후보. PT1/PT2에서는 비어 있을 수 있다.")
        List<Map<String, Object>> candidateAngles,
        @Schema(description = "선택형 decision card 목록. PT1/PT2에서는 비어 있을 수 있다.")
        List<Map<String, Object>> decisionCards,
        @Schema(description = """
                프론트가 렌더링할 질문 카드/채팅 질문. PT2에서는 첫 번째 질문만 사용한다.
                핵심 key: questionId, slotKey, title, question, responseType, fields, options, allowCustom, referenceInsight, reasonWhyAsked.
                worker raw surface가 snake_case를 섞어 내려줄 수 있으나 API 예시는 camelCase를 기준으로 한다.
                """, example = """
                [
                  {
                    "questionId": "q_core_subject",
                    "slotKey": "core_subject",
                    "title": "홍보할 상품 구체화",
                    "question": "어떤 로봇청소기인지 기획에 바로 쓸 수 있게 구체적인 정보를 입력해 주세요.",
                    "responseType": "form",
                    "fields": [
                      {
                        "fieldKey": "product_name",
                        "label": "상품명/모델명",
                        "required": true,
                        "inputType": "text",
                        "placeholder": "예: 로보락 Q Revo S"
                      }
                    ],
                    "options": [],
                    "allowCustom": false,
                    "referenceInsight": "레퍼런스는 제품 특장점을 구체 장면으로 증명합니다.",
                    "reasonWhyAsked": "상품 정보가 구체적이어야 훅과 데모 컷이 선명해집니다."
                  },
                  {
                    "questionId": "q_proof_source",
                    "slotKey": "proof_source",
                    "title": "믿게 만들 근거",
                    "question": "상품 성능을 증명하기 위해 어떤 장면을 보여줄까요?",
                    "responseType": "single_select_with_custom",
                    "fields": [],
                    "options": [
                      {
                        "optionId": "a",
                        "label": "머리카락이나 먼지가 제거되는 전후 비교",
                        "value": "머리카락이나 먼지가 제거되는 전후 비교"
                      }
                    ],
                    "allowCustom": true
                  }
                ]
                """)
        List<Map<String, Object>> clarifyingQuestions,
        @Schema(description = """
                canonical slot state. required_slots, filled_slots, missing_slots, slot_readiness 등을 담는다.
                프론트는 디버그/검수 화면 외에는 planningSurface를 우선 사용한다.
                """, example = """
                {
                  "required_slots": ["core_subject", "target_audience", "proof_source"],
                  "filled_slots": {
                    "core_subject": "로보락 Q Revo S 50만원대 로봇청소기",
                    "target_audience": "반려동물 털 때문에 매일 청소해야 하는 사람"
                  },
                  "missing_slots": ["proof_source"],
                  "blocking_slots": ["proof_source"],
                  "slot_status": {
                    "core_subject": "usable",
                    "proof_source": "missing"
                  },
                  "slot_readiness": {
                    "proof_source": {
                      "score": 1,
                      "level": "missing",
                      "reason": "실제 증명 장면이 아직 부족합니다."
                    }
                  }
                }
                """)
        Map<String, Object> canonicalSlotState,
        @Schema(description = """
                planning raw/derived artifacts. PT2 ready_to_finalize, detail_gap_state, evaluation trace 등을 포함할 수 있다.
                backend/AI 디버그와 fallback 판정용 raw surface이며 화면은 planningSurface를 우선 읽는다.
                """, example = """
                {
                  "ready_to_finalize": false,
                  "detail_gap_state": {
                    "is_sufficient": false,
                    "missing_slots": ["proof_source"],
                    "next_question": {
                      "question_id": "q_proof_source",
                      "slot_key": "proof_source",
                      "title": "증명 장면 보강",
                      "question": "전후 비교를 보여줄 수 있는 실제 장면이나 자료가 있나요?",
                      "reason": "촬영가이드와 스크립트에서 신뢰 근거 컷을 만들기 위해 필요합니다."
                    }
                  },
                  "evaluation_trace": {
                    "planning_mode": "detail_interview",
                    "readiness_level": "DRAFTABLE"
                  }
                }
                """)
        Map<String, Object> planningArtifacts,
        @Schema(description = """
                프론트가 우선 읽는 planning UI surface.
                PT2 finalize 버튼은 ready_to_finalize=true이고 clarifyingQuestions가 비어 있을 때 노출한다.
                detail_gap_state.next_question은 clarifyingQuestions[0] 생성 근거로 사용된다.
                """, example = """
                {
                  "ready_to_finalize": true,
                  "detail_gap_state": {
                    "is_sufficient": true,
                    "answered_slots": ["proof_source", "usage_context"],
                    "missing_slots": [],
                    "next_question": null
                  },
                  "slot_readiness": {
                    "proof_source": {
                      "score": 3,
                      "level": "usable"
                    }
                  }
                }
                """)
        Map<String, Object> planningSurface,
        @Schema(description = "품질/상태 평가 trace")
        Map<String, Object> evaluationTrace,
        @Schema(description = "AI/runtime latency trace")
        Map<String, Object> latencyTrace,
        @Schema(description = "planning transcript. control message가 포함될 수 있으므로 프론트에서 숨김 처리한다.")
        List<PlanningMessageResponse> messages,
        @Schema(description = "최종 기획안 생성이 완료되어 generation 단계로 넘어갈 수 있는지 여부. MVP에서는 별도 사용자 승인 화면을 노출하지 않는다.", example = "false")
        boolean readyForApproval,
        @Schema(description = "planning failure surface. null이면 현재 표시할 장애 없음")
        FailureSurfaceResponse failure,
        @Schema(description = "Project status", example = "PLANNING_IN_PROGRESS")
        String projectStatus,
        @Schema(description = "현재 project step", example = "PLANNING")
        String currentStep
) {
}
