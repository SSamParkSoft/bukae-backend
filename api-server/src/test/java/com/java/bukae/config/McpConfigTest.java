package com.java.bukae.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.RegexPatternTypeFilter;
import org.springframework.mock.env.MockEnvironment;
import java.util.regex.Pattern;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class McpConfigTest {
    private final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SecurityAutoConfiguration.class, PropertyPlaceholderAutoConfiguration.class,
                    WebMvcAutoConfiguration.class, JacksonAutoConfiguration.class))
            .withUserConfiguration(McpConfig.class, McpAuthorizationPersistenceConfig.class, WebHarness.class);

    @Test
    void mcpIsDisabledByDefaultAndCannotFallThroughToWebAuthentication() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean("mcpServer");
            assertThat(context).doesNotHaveBean("mcpRequestLimitFilter");
            assertThat(context).doesNotHaveBean("mcpReadLimits");
            assertThat(context).doesNotHaveBean("mcpCredentialCleanup");
            assertThat(context).doesNotHaveBean("mcpCredentialCleanupScheduler");
            var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
            for (String path : new String[]{"/mcp", "/mcp/", "/mcp/child"}) {
                mvc.perform(get(path)).andExpect(status().isForbidden());
                mvc.perform(post(path).header("Authorization", "Bearer web-token"))
                        .andExpect(status().isForbidden());
                // 이미 인증된 웹 사용자도 MCP 권한으로 승격하면 안 된다.
                mvc.perform(get(path).with(jwt())).andExpect(status().isForbidden());
            }
            mvc.perform(get("/existing-http")).andExpect(status().isOk())
                    .andExpect(content().string("unchanged"));
        });
    }

    @Test
    void enablingTransportStillDoesNotEnableUserAccessBeforeM1() {
        contextRunner.withPropertyValues("app.mcp.enabled=true").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean("mcpServer");
            var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
            mvc.perform(post("/mcp").with(jwt()).contentType("application/json")
                    .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"}"))
                    .andExpect(status().isForbidden());
        });
    }

    @Test
    void componentScanRequiresBothFlagsForReadToolsEvenWhenNestedConfigurationIsDiscoveredDirectly() {
        // 실제 앱의 package scan은 중첩 구성도 독립 발견한다. 전송만 OFF인 중지 설정에서도
        // 조회 bean이 SchemaGenerator를 요구해 기존 앱 부팅을 막지 않아야 한다.
        for (boolean transport : new boolean[]{false, true}) {
            for (boolean auth : new boolean[]{false, true}) {
                var scanner = new ClassPathScanningCandidateComponentProvider(false);
                scanner.addIncludeFilter(new RegexPatternTypeFilter(Pattern.compile(".*McpConfig.*ReadToolsConfiguration")));
                scanner.setEnvironment(new MockEnvironment()
                        .withProperty("app.mcp.enabled", String.valueOf(transport))
                        .withProperty("app.mcp.auth.enabled", String.valueOf(auth)));
                var candidates = scanner.findCandidateComponents("com.java.bukae.config");
                assertThat(candidates).hasSize(transport && auth ? 1 : 0);
            }
        }
    }

    @Test
    void componentScanRegistersCreateOnlyWhenTransportAuthAndCreateAreEnabled() {
        for (boolean transport : new boolean[]{false, true}) {
            for (boolean auth : new boolean[]{false, true}) {
                for (boolean create : new boolean[]{false, true}) {
                    var scanner = new ClassPathScanningCandidateComponentProvider(false);
                    scanner.addIncludeFilter(new RegexPatternTypeFilter(Pattern.compile(".*McpConfig.*CreateToolsConfiguration")));
                    scanner.setEnvironment(new MockEnvironment()
                            .withProperty("app.mcp.enabled", String.valueOf(transport))
                            .withProperty("app.mcp.auth.enabled", String.valueOf(auth))
                            .withProperty("app.mcp.reference-create-enabled", String.valueOf(create)));
                    assertThat(scanner.findCandidateComponents("com.java.bukae.config"))
                            .hasSize(transport && auth && create ? 1 : 0);
                }
            }
        }
    }

    @Test
    void createFlagCannotRegisterToolsWithoutAuthentication() {
        contextRunner.withPropertyValues("app.mcp.enabled=true", "app.mcp.reference-create-enabled=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean("referenceAnalysisCreateTools");
                    assertThat(context).doesNotHaveBean("referenceAnalysisTools");
                    assertThat(context).doesNotHaveBean("referencePlanningTools");
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class WebHarness {
        @Bean
        SecurityFilterChain webChain(HttpSecurity http) throws Exception {
            return http.csrf(AbstractHttpConfigurer::disable)
                    .authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).build();
        }

        @Bean
        ExistingEndpoint existingEndpoint() {
            return new ExistingEndpoint();
        }
    }

    @RestController
    static class ExistingEndpoint {
        @GetMapping("/existing-http")
        String existing() {
            return "unchanged";
        }
    }
}
