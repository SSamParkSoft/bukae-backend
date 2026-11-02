package com.java.bukae.security.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.ui.ExtendedModelMap;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

/** 실제 컨트롤러 모델과 Thymeleaf를 함께 검증해 운영 템플릿의 표시·폼 분기를 보호한다. */
class McpConsentRenderingTest {
    private final McpBrowserFlowService flows = mock(McpBrowserFlowService.class);
    private final McpConsentController controller = new McpConsentController(flows);
    private final SpringTemplateEngine engine = engine();

    @Test
    void exactNamesGetKnownIconsWhileOtherNamesStayEscapedAndGeneric() {
        for (String name : Set.of("ChatGPT", "ChatGPT (dynamic registration)")) {
            assertThat(consent(name, Set.of("reference:read", "reference:create")))
                    .contains("<span>ChatGPT</span>", "/mcp-auth/assets/openai.svg")
                    .doesNotContain("dynamic registration", "claude.svg");
        }
        for (String name : Set.of("Claude", "Claude (dynamic registration)")) {
            assertThat(consent(name, Set.of("reference:read")))
                    .contains("<span>Claude</span>", "/mcp-auth/assets/claude.svg")
                    .doesNotContain("dynamic registration", "openai.svg");
        }
        for (String name : Set.of("ChatGPT helper", "Untrusted Claude", "<script>alert(1)</script>")) {
            assertThat(consent(name, Set.of("reference:read")))
                    .doesNotContain("openai.svg", "claude.svg", "<script>")
                    .contains("<rect", name.replace("<", "&lt;").replace(">", "&gt;"));
        }
    }

    @Test
    void permissionCopyAndBothPostFormsPreserveAuthorizationInputs() {
        String html = consent("ChatGPT", Set.of("reference:read", "reference:create"));
        assertThat(html).contains("조회수·좋아요·댓글 수 확인", "플랫폼·카테고리별로 골라 보기",
                "조회수·좋아요순으로 정렬", "분석을 바탕으로 기획 프롬프트 받기", "영상 링크로 분석 요청·결과 확인", "동일한 요금제·이용 권한 정책",
                "name=\"scope\" value=\"reference:read\"", "name=\"scope\" value=\"reference:create\"",
                "name=\"decision\" value=\"approve\"", "name=\"decision\" value=\"cancel\"");
        for (String repeated : Set.of("<form method=\"post\" action=\"/oauth2/authorize\">",
                "name=\"_csrf\" value=\"fixture-csrf\"", "name=\"client_id\" value=\"fixture-client\"",
                "name=\"state\" value=\"fixture-state\"")) {
            assertThat(html.split(java.util.regex.Pattern.quote(repeated), -1)).hasSize(3);
        }
        assertThat(consent("Claude", Set.of("reference:read"))).doesNotContain(
                "새 영상 분석 요청", "영상 링크로 분석 요청·결과 확인", "동일한 요금제·이용 권한 정책", "value=\"reference:create\"");
        assertThat(consent("Claude", Set.of("reference:create"))).doesNotContain(
                "저장된 레퍼런스 조회", "플랫폼·카테고리별로 골라 보기", "value=\"reference:read\"");
    }

    @Test
    void accountPhotoUsesHttpsAndKeepsFallbackWithoutSendingConsentReferrer() {
        assertThat(consent("ChatGPT", Set.of("reference:read"), "Creator", "creator@example.test",
                "https://images.example.test/avatar.png"))
                .contains("src=\"https://images.example.test/avatar.png\"", "referrerpolicy=\"no-referrer\"",
                        "onerror=\"this.remove()\"", "bk-avatar", "<circle cx=\"12\" cy=\"8\"");
        for (String invalid : Set.of("", "  ", "http://images.example.test/avatar.png",
                "javascript:alert(1)", "//images.example.test/avatar.png", "https://", "not a url")) {
            String html = consent("ChatGPT", Set.of("reference:read"), "Creator", "creator@example.test", invalid);
            assertThat(html).doesNotContain("referrerpolicy=", "onerror=");
        }
    }

    @Test
    void errorHasNoConsentControls() {
        assertThat(error()).contains("연결을 완료하지 못했어요", "로그인이 완료되지 않았습니다.", "role=\"alert\"")
                .doesNotContain("<form", "name=\"decision\"", "이 앱에 다음 권한을 허용합니다.");
    }

    @Test
    void assetsStayLocalAndOptionalPreviewUsesActualRenderer() throws IOException {
        String html = consent("ChatGPT", Set.of("reference:read", "reference:create"));
        assertThat(html).doesNotContain("https://", "<script");
        for (String asset : Set.of("bukae.svg", "openai.svg", "claude.svg", "SUIT-Regular.woff2",
                "SUIT-Medium.woff2", "SUIT-OFL.txt", "simple-icons-LICENSE.txt")) {
            assertThat(getClass().getResource("/static/mcp-auth/assets/" + asset)).isNotNull();
        }
        // 로컬 검수에만 fixture를 출력한다. 실제 사용자·토큰 데이터는 기록하지 않는다.
        String preview = System.getenv("MCP_CONSENT_PREVIEW_DIR");
        if (preview == null) return;
        Path directory = Path.of(preview);
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("chatgpt.html"), html);
        Files.writeString(directory.resolve("profile.html"), consent("ChatGPT", Set.of("reference:read", "reference:create"),
                "샘플 계정", "creator@example.com", "https://images.example.test/avatar.svg"));
        Files.writeString(directory.resolve("claude.html"), consent("Claude (dynamic registration)", Set.of("reference:read")));
        Files.writeString(directory.resolve("unknown.html"), consent("<외부 앱> VeryLongUnknownApplicationName".repeat(4), Set.of("reference:read", "reference:create"), "아주긴샘플계정이름".repeat(6), "longcreator".repeat(8) + "@example.com"));
        Files.writeString(directory.resolve("error.html"), error());
        Path target = directory.resolve("mcp-auth/assets");
        Files.createDirectories(target);
        try (var files = Files.list(Path.of("src/main/resources/static/mcp-auth/assets"))) {
            for (Path file : files.toList()) {
                Files.copy(file, target.resolve(file.getFileName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private String consent(String name, Set<String> scopes) {
        return consent(name, scopes, "샘플 계정", "creator@example.com");
    }

    private String consent(String name, Set<String> scopes, String userName, String email) {
        return consent(name, scopes, userName, email, null);
    }

    private String consent(String name, Set<String> scopes, String userName, String email, String photo) {
        var request = new MockHttpServletRequest();
        var user = new McpBrowserFlowService.BrowserUser(UUID.fromString("11111111-1111-4111-8111-111111111111"), userName, email, photo);
        when(flows.consent(request, "fixture-state")).thenReturn(
                new McpBrowserFlowService.Consent(user, "fixture-client", name, "fixture-state", scopes));
        var model = new ExtendedModelMap();
        assertThat(controller.consent(request, "fixture-state", model)).isEqualTo("mcp/consent");
        model.addAttribute("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "fixture-csrf"));
        return engine.process("mcp/consent", new Context(java.util.Locale.KOREAN, model));
    }

    private String error() {
        var model = new ExtendedModelMap();
        assertThat(controller.resume(new MockHttpServletRequest(), "login_failed", model)).isEqualTo("mcp/consent");
        return engine.process("mcp/consent", new Context(java.util.Locale.KOREAN, model));
    }

    private static SpringTemplateEngine engine() {
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        var engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine;
    }
}
