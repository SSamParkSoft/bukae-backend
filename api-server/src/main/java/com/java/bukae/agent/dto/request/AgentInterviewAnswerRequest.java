package com.java.bukae.agent.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 프론트엔드로부터 유저의 인터뷰 응답을 전달받는 요청 DTO
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class AgentInterviewAnswerRequest {

    @NotBlank(message = "답변 내용은 필수입니다.")
    private String answer;

}
