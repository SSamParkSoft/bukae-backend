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
