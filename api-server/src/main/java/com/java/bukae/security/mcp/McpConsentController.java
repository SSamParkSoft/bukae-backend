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
        var consent = flows.consent(request, state);
        model.addAttribute("consent", consent);
        model.addAttribute("clientPresentation", ClientPresentation.from(consent.clientName()));
        return "mcp/consent";
    }

    /** 표시 전용 매핑. 등록된 전체 이름만 인식하며 OAuth client 식별·권한에는 관여하지 않는다. */
    public record ClientPresentation(String name, String icon) {
        static ClientPresentation from(String name) {
            return switch (name) {
                case "ChatGPT", "ChatGPT (dynamic registration)" ->
                        new ClientPresentation("ChatGPT", "openai");
                case "Claude", "Claude (dynamic registration)" ->
                        new ClientPresentation("Claude", "claude");
                default -> new ClientPresentation(name, "generic");
            };
        }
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
