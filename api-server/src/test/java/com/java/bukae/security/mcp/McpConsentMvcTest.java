package com.java.bukae.security.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.java.bukae.config.McpBrowserSecurityConfig;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.thymeleaf.ThymeleafAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.util.regex.Pattern;

/** MVC 렌더링한 실제 폼을 제출해 CSRF와 정적 리소스 요청 사이의 경계를 보호한다. */
class McpConsentMvcTest {
    @ParameterizedTest
    @ValueSource(strings = {"approve", "cancel"})
    void renderedDecisionSurvivesLocalAssetRequests(String decision) throws Exception {
        var user = new McpBrowserFlowService.BrowserUser(UUID.randomUUID(), "Creator", "creator@example.test", null);
        var consent = new McpBrowserFlowService.Consent(user, "client", "ChatGPT", "pending-state", Set.of("reference:read"));
        var flows = spy(new McpBrowserFlowService("https://api.example/mcp", null, null, null, null));
        doReturn(Optional.of(user)).when(flows).browserUser(any());
        doReturn(consent).when(flows).consent(any(), eq("pending-state"));
        new WebApplicationContextRunner().withUserConfiguration(Application.class)
                .withPropertyValues("app.mcp.auth.enabled=true")
                .withBean(McpBrowserFlowService.class, () -> flows)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
                    var session = new MockHttpSession();
                    session.setAttribute(McpBrowserFlowService.FLOW_ATTRIBUTE,
                            new McpBrowserFlowService.Flow(OAuth2AuthorizationRequest.authorizationCode()
                                    .authorizationUri("https://api.example/oauth2/authorize").clientId("client")
                                    .redirectUri("https://client.example/callback").build(), "", user.id()));
                    var page = mvc.perform(get("/mcp-auth/consent").param("state", "pending-state").session(session))
                            .andExpect(status().isOk()).andReturn();
                    String html = page.getResponse().getContentAsString();
                    var forms = Pattern.compile("<form\\b.*?</form>", Pattern.DOTALL).matcher(html);
                    assertThat(forms.find()).isTrue();
                    if (decision.equals("cancel")) assertThat(forms.find()).isTrue();
                    String form = forms.group();
                    var submission = post("/oauth2/authorize").session(session).param("decision", decision);
                    var inputs = Pattern.compile("<input[^>]*name=\"([^\"]+)\"[^>]*value=\"([^\"]*)\"[^>]*>").matcher(form);
                    var fields = new LinkedHashMap<String, List<String>>();
                    while (inputs.find()) fields.computeIfAbsent(inputs.group(1), ignored -> new ArrayList<>()).add(inputs.group(2));
                    assertThat(fields).containsKeys("_csrf", "client_id", "state");
                    assertThat(fields.containsKey("scope")).isEqualTo(decision.equals("approve"));
                    assertThat(fields.get("_csrf")).hasSize(1);
                    fields.forEach((name, values) -> submission.param(name, values.toArray(String[]::new)));
                    var csrfRepository = context.getBean(HttpSessionCsrfTokenRepository.class);
                    var csrfBeforeAssets = csrfRepository.loadToken(page.getRequest());
                    assertThat(csrfBeforeAssets).as("session csrf after rendering").isNotNull();
                    clearInvocations(flows);
                    for (String asset : List.of("bukae.svg", "openai.svg", "SUIT-Regular.woff2", "SUIT-Medium.woff2")) {
                        var assetResult = mvc.perform(get("/mcp-auth/assets/" + asset).session(session)).andExpect(status().isOk()).andReturn();
                        assertThat(csrfRepository.loadToken(assetResult.getRequest())).as("CSRF retained after " + asset).isNotNull();
                        assertThat(csrfRepository.loadToken(assetResult.getRequest()).getToken().equals(csrfBeforeAssets.getToken())).as("CSRF unchanged after " + asset).isTrue();
                    }
                    verify(flows, never()).browserUser(any());
                    // 불변 토큰을 유지해도 위조 및 중복 필드는 계속 거절해야 한다.
                    for (String invalidField : List.of("_csrf", "state", "client_id", "decision", "scope")) {
                        var invalid = post("/oauth2/authorize").session(session);
                        fields.forEach((name, values) -> invalid.param(name, values.toArray(String[]::new)));
                        invalid.param("decision", decision);
                        invalid.param(invalidField, "invalid-extra-value");
                        mvc.perform(invalid).andExpect(status().isForbidden());
                    }
                    var forged = post("/oauth2/authorize").session(session).param("decision", decision);
                    fields.forEach((name, values) -> {
                        if (!name.equals("_csrf")) forged.param(name, values.toArray(String[]::new));
                    });
                    forged.param("_csrf", "forged-token");
                    mvc.perform(forged).andExpect(status().isForbidden());
                    mvc.perform(submission).andExpect(status().isOk());
                });
    }
    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({WebMvcAutoConfiguration.class, ThymeleafAutoConfiguration.class, SecurityAutoConfiguration.class})
    @Import(McpConsentController.class)
    static class Application {
        @Bean HttpSessionCsrfTokenRepository csrf() { return new HttpSessionCsrfTokenRepository(); }
        @Bean @Order(-12) SecurityFilterChain browser(HttpSecurity http, McpBrowserFlowService flows, HttpSessionCsrfTokenRepository csrf) throws Exception {
            return org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                    new McpBrowserSecurityConfig(), "mcpBrowserChain", http, flows, csrf);
        }
        @Bean @Order(-10) SecurityFilterChain authorize(HttpSecurity http, McpBrowserFlowService flows, HttpSessionCsrfTokenRepository csrf) throws Exception {
            return http.securityMatcher("/oauth2/authorize").csrf(AbstractHttpConfigurer::disable)
                    .addFilterAfter(new McpBrowserAuthenticationFilter(flows, csrf), LogoutFilter.class)
                    .authorizeHttpRequests(a -> a.anyRequest().permitAll()).build();
        }
        @Bean Submission endpoint() { return new Submission(); }
    }
    @RestController static class Submission {
        @PostMapping("/oauth2/authorize") String approve() { return "accepted"; }
    }
}
