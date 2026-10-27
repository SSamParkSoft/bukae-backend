package com.java.bukae.config;

import com.java.bukae.security.mcp.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.transaction.PlatformTransactionManager;
import java.time.Clock;

@Configuration(proxyBeanMethods = false)
public class McpDynamicRegistrationConfig {
    @Bean
    @Order(-30)
    SecurityFilterChain mcpDynamicRegistration(HttpSecurity http,
            @Value("${app.mcp.auth.enabled:false}") boolean auth,
            @Value("${app.mcp.dcr.enabled:false}") boolean enabled,
            @Value("${app.mcp.auth.issuer:}") String issuer,
            @Value("${app.mcp.dcr.max-body-bytes:16384}") int bytes,
            @Value("${app.mcp.dcr.per-ip-per-minute:10}") int perIp,
            @Value("${app.mcp.dcr.global-per-minute:60}") int global) throws Exception {
        // Registration has no browser session, initial access token, or user authorization.
        return http.securityMatcher("/oauth2/register")
                .csrf(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .sessionManagement(session -> session.sessionCreationPolicy(org.springframework.security.config.http.SessionCreationPolicy.STATELESS))
                .addFilterBefore(new McpDcrFilter(auth && enabled, issuer, bytes, perIp, global, Clock.systemUTC()), LogoutFilter.class)
                .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
                .build();
    }

    @Bean
    @ConditionalOnProperty(name = "app.mcp.auth.enabled", havingValue = "true")
    McpDcrService mcpDcrService(JdbcTemplate jdbc, RegisteredClientRepository clients,
            PlatformTransactionManager manager, @Value("${app.mcp.dcr.max-clients:10000}") int maximum) {
        return new McpDcrService(jdbc, clients, manager, maximum);
    }
}
