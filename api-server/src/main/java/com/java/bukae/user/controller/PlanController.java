package com.java.bukae.user.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.plan.UserPlanResponse;
import com.java.bukae.user.service.plan.PlanQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/user/plan")
@RequiredArgsConstructor
public class PlanController {
    private final PlanQueryService planQueryService;

    @GetMapping
    public ResponseEntity<UserPlanResponse> get(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(name = "includeGift", defaultValue = "false") boolean includeGift) {
        return ResponseEntity.ok(planQueryService.get(principal.getId(), includeGift));
    }
}
