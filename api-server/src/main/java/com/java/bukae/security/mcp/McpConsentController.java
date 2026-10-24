package com.java.bukae.security.mcp;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
@ConditionalOnProperty(name = "app.mcp.auth.enabled", havingValue = "true")
public class McpConsentController {
    private final McpBrowserFlowService flows;

    public McpConsentController(McpBrowserFlowService flows) {
        this.flows = flows;
    }

    @GetMapping("/mcp-auth/consent")
    String consent(HttpServletRequest request, @RequestParam String state, Model model) {
        model.addAttribute("consent", flows.consent(request, state));
        return "mcp/consent";
    }

    @GetMapping("/mcp-auth/resume")
    String resume(
            HttpServletRequest request, @RequestParam(required = false) String error, Model model) {
        if (error != null) {
            model.addAttribute("error", "로그인이 완료되지 않았습니다. 앱에서 다시 연결해 주세요.");
            return "mcp/consent";
        }
        return "redirect:" + flows.resume(request);
    }
}
