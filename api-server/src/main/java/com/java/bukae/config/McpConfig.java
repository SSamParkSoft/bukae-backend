package com.java.bukae.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.victools.jsonschema.generator.Option;
import com.github.victools.jsonschema.generator.MemberScope;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import com.github.victools.jsonschema.generator.OptionPreset;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import com.github.victools.jsonschema.generator.SchemaVersion;
import com.github.victools.jsonschema.module.jackson.JacksonModule;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationModule;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationOption;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.common.McpTransportContext;
import com.java.bukae.security.mcp.McpRequestPrincipal;
import java.util.Map;
import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import java.util.List;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/** MCP 전송 등록과 웹 인증에서 분리된 진입 경계를 구성한다. */
@Configuration(proxyBeanMethods = false)
@org.springframework.context.annotation.Import(McpResourceSecurityConfig.class)
public class McpConfig {
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "app.mcp.enabled", havingValue = "true")
    public static class TransportConfiguration {
        @Bean
        SchemaGenerator mcpSchemaGenerator(ObjectMapper objectMapper) {
            // schema 광고와 실제 검증은 별개다. @NotBlank 공백·소유권 등 schema로
            // 표현되지 않는 조건은 각 도구에서 기존 Validator/service로 검사해야 한다.
            var builder = new SchemaGeneratorConfigBuilder(objectMapper,
                    SchemaVersion.DRAFT_2020_12, OptionPreset.PLAIN_JSON)
                    .with(new JacksonModule())
                    .with(new JakartaValidationModule(
                            JakartaValidationOption.NOT_NULLABLE_FIELD_IS_REQUIRED,
                            JakartaValidationOption.NOT_NULLABLE_METHOD_IS_REQUIRED))
                    .with(Option.NULLABLE_FIELDS_BY_DEFAULT, Option.NULLABLE_ARRAY_ITEMS_ALLOWED);
            // victools의 nullable 기본값은 배열 원소에는 적용되지 않는다. 원소 제약이 없는
            // List<UUID>를 List<@NotNull UUID>로 광고하지 않도록 Jakarta null 허용 의미를 맞춘다.
            builder.forFields().withNullableCheck(TransportConfiguration::nullableContainerItem);
            builder.forMethods().withNullableCheck(TransportConfiguration::nullableContainerItem);
            return new SchemaGenerator(builder.build());
        }

        private static Boolean nullableContainerItem(MemberScope<?, ?> scope) {
            if (!scope.isFakeContainerItemScope()) return null;
            return scope.getContainerItemAnnotation(NotNull.class) == null
                    && scope.getContainerItemAnnotation(NotBlank.class) == null
                    && scope.getContainerItemAnnotation(NotEmpty.class) == null;
        }

        @Bean
        HttpServletStatelessServerTransport mcpTransport(ObjectMapper objectMapper,
                @Value("${app.mcp.allowed-hosts:localhost:*,127.0.0.1:*}") List<String> allowedHosts) {
            // 공개 활성화 시 고정 resource host/origin과 전용 인증을 함께 설정해야 한다.
            org.springframework.util.Assert.notEmpty(allowedHosts, "MCP allowed hosts must not be empty");
            var headers = DefaultServerTransportSecurityValidator.builder();
            allowedHosts.forEach(headers::allowedHost);
            return HttpServletStatelessServerTransport.builder()
                    .jsonMapper(new JacksonMcpJsonMapper(objectMapper))
                    .messageEndpoint("/mcp")
                    .contextExtractor(request -> {
                        Object principal = request.getAttribute(McpRequestPrincipal.ATTRIBUTE);
                        return principal instanceof McpRequestPrincipal verified
                                ? McpTransportContext.create(Map.of(McpRequestPrincipal.ATTRIBUTE, verified))
                                : McpTransportContext.EMPTY;
                    })
                    .maxRequestSize(64 * 1024)
                    .httpHeaderValidator(headers.build())
                    .build();
        }

        @Bean
        ServletRegistrationBean<HttpServletStatelessServerTransport> mcpServlet(
                HttpServletStatelessServerTransport mcpTransport) {
            var registration = new ServletRegistrationBean<>(mcpTransport, "/mcp");
            registration.setAsyncSupported(true);
            return registration;
        }

        @Bean(destroyMethod = "close")
        McpStatelessSyncServer mcpServer(HttpServletStatelessServerTransport mcpTransport,
                ObjectMapper objectMapper) {
            // 인증·연결 관리 단계에는 실제 데이터 도구를 등록하지 않는다. 테스트 probe도 운영 bean에 넣지 않는다.
            return McpServer.sync(mcpTransport)
                    .jsonMapper(new JacksonMcpJsonMapper(objectMapper))
                    .serverInfo("bukae", "0.0.1")
                    .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
                    .build();
        }
    }

    @Bean
    @Order(0)
    @ConditionalOnProperty(name = "app.mcp.auth.enabled", havingValue = "false", matchIfMissing = true)
    SecurityFilterChain mcpSecurityFilterChain(HttpSecurity http) throws Exception {
        // auth OFF에서는 전송 설정과 무관하게 M0 차단을 유지한다.
        // 웹 JWT·쿠키가 MCP 인증으로 해석되지 않도록 메인 필터 체인보다 먼저 차단한다.
        return http.securityMatcher("/mcp", "/mcp/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) ->
                                response.setStatus(HttpServletResponse.SC_FORBIDDEN))
                        .accessDeniedHandler((request, response, exception) ->
                                response.setStatus(HttpServletResponse.SC_FORBIDDEN)))
                .build();
    }
}
