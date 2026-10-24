package com.java.bukae.config;

import com.java.bukae.security.mcp.*;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.auth.RefreshSessionService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.*;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.mcp.auth.enabled", havingValue = "true")
public class McpBrowserSecurityConfig {
    @Bean
    McpBrowserFlowService mcpBrowserFlows(
            @Value("${app.mcp.auth.resource}") String resource,
            RegisteredClientRepository clients,
            OAuth2AuthorizationService authorizations,
            RefreshSessionService sessions,
            UserRepository users) {
        return new McpBrowserFlowService(resource, clients, authorizations, sessions, users);
    }

    @Bean
    HttpSessionCsrfTokenRepository mcpBrowserCsrf() {
        return new HttpSessionCsrfTokenRepository();
    }

    @Bean
    @Order(-12)
    SecurityFilterChain mcpBrowserChain(
            HttpSecurity http, McpBrowserFlowService flows, HttpSessionCsrfTokenRepository csrf)
            throws Exception {
        return http.securityMatcher("/mcp-auth/**")
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .securityContext(
                        context ->
                                context.securityContextRepository(
                                        new NullSecurityContextRepository()))
                .csrf(config -> config.csrfTokenRepository(csrf))
                .addFilterAfter(
                        new McpBrowserAuthenticationFilter(flows, csrf),
                        org.springframework.security.web.authentication.logout.LogoutFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }
}
