/**
 * Project API contract packages.
 *
 * <p>request/response DTO는 공개 API 계약이며, 현재 HTTP controller가 사용한다.
 * 같은 계약을 사용하는 MCP adapter도 기존 정의를 재사용할 수 있다.
 * 전송 방식별 입력 차이와 응답 포장은 각 adapter가 담당한다.</p>
 *
 * <p>internal DTO는 runtime 내부 계약으로 유지하며 공개 API에 노출하지 않는다.
 * Temporal workflow signal DTO도 공개 요청/응답으로 재사용하지 않는다.</p>
 */
package com.java.bukae.project.dto;
