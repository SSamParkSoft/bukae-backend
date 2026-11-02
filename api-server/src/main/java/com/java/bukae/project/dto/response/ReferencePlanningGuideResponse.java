package com.java.bukae.project.dto.response;

/** 웹과 MCP가 함께 사용하는 버전 고정 기획 지침. 분석 결과는 기존 조회로 제공한다. */
public record ReferencePlanningGuideResponse(String version, String instructions) { }
