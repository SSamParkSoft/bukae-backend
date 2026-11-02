package com.java.bukae.project.mcp;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.java.bukae.config.McpConfig;
import com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest;
import com.java.bukae.project.ideation.ReferenceIdeationResponse;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.json.schema.jackson2.DefaultJsonSchemaValidator;
import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.validation.Validation;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.net.URI;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Arrays;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 인증을 우회하는 이 서버는 테스트 클래스에만 존재하며 실제 사용자 service를 등록하지 않는다. */
@SpringBootTest(classes = McpProtocolTest.TransportHarness.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.mcp.enabled=true")
class McpProtocolTest {
    private static final String PUBLIC_ROOT = "contracts/reference-ideation-public-v1/";
    @LocalServerPort int port;
    @Autowired McpStatelessSyncServer server;
    @Autowired SchemaGenerator generator;
    @Autowired ObjectMapper mapper;

    @Test
    void sdkClientNegotiatesAndListsNoProductionToolsThenExercisesDtoAndPublicFixtureSchemas() throws Exception {
        var input = generator.generateSchema(CreateReferenceAnalysisRequest.class);
        assertThat(input.path("properties").propertyStream().map(Map.Entry::getKey).toList())
                .containsExactlyInAnyOrder("sourceUrl", "title", "categoryIds", "memo");
        assertThat(input.path("required").toString()).contains("sourceUrl");
        assertThat(input.path("properties").path("sourceUrl").path("maxLength").asInt()).isEqualTo(2000);
        assertThat(input.path("properties").path("title").path("maxLength").asInt()).isEqualTo(200);
        assertThat(input.path("properties").path("memo").path("maxLength").asInt()).isEqualTo(1000);
        assertThat(input.path("properties").path("categoryIds").path("maxItems").asInt()).isEqualTo(10);
        // SDK tool 경계의 unknown-field 정책만 닫는다. 기존 HTTP DTO/reader 정책은 바꾸지 않는다.
        input.put("additionalProperties", false);
        var schema = mapper.convertValue(input, new TypeReference<Map<String, Object>>() {});
        var publicSchema = resource("schemas/response.schema.json");
        var outputSchema = mapper.convertValue(publicSchema, new TypeReference<Map<String, Object>>() {});
        var output = mapper.treeToValue(resource("fixtures/response-completed.json"), ReferenceIdeationResponse.class);
        var calls = new AtomicInteger();
        var transport = HttpClientStreamableHttpTransport.builder(baseUrl())
                .jsonMapper(new JacksonMcpJsonMapper(mapper)).endpoint("/mcp").build();
        try (var client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build();
             var validators = Validation.buildDefaultValidatorFactory()) {
            var initialized = client.initialize();
            assertThat(initialized.protocolVersion()).isEqualTo("2025-11-25");
            assertThat(initialized.serverInfo().icons()).containsExactly(
                    McpSchema.Icon.builder("https://mcp.bukae.co.kr/mcp-auth/assets/bukae.svg")
                            .mimeType("image/svg+xml").sizes(List.of("48x48")).build());
            assertThat(client.listTools().tools()).isEmpty();
            assertThat(server.listTools()).isEmpty();
            var probe = McpSchema.Tool.builder("schema_probe", schema).outputSchema(outputSchema).build();
            server.addTool(McpStatelessServerFeatures.SyncToolSpecification.builder().tool(probe)
                    .callHandler((exchange, request) -> {
                        calls.incrementAndGet();
                        try {
                            var dto = mapper.readerFor(CreateReferenceAnalysisRequest.class)
                                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                                    .readValue(mapper.writeValueAsBytes(request.arguments()));
                            if (!validators.getValidator().validate(dto).isEmpty()) {
                                return McpSchema.CallToolResult.builder().isError(true)
                                        .addTextContent("Invalid input").build();
                            }
                            return McpSchema.CallToolResult.builder()
                                    .structuredContent(mapper.convertValue(output, new TypeReference<Map<String, Object>>() {}))
                                    .addTextContent("Public fixture").build();
                        } catch (Exception invalidInput) {
                            return McpSchema.CallToolResult.builder().isError(true)
                                    .addTextContent("Invalid input").build();
                        }
                    }).build());
            try {
                assertThat(client.listTools().tools()).extracting(McpSchema.Tool::name).containsExactly("schema_probe");
                for (Map<String, Object> invalid : List.of(
                        Map.<String, Object>of(), Map.<String, Object>of("sourceUrl", 5),
                        Map.<String, Object>of("sourceUrl", "x".repeat(2001)),
                        Map.<String, Object>of("sourceUrl", "https://example.com", "extra", true),
                        Map.<String, Object>of("sourceUrl", "https://example.com", "categoryIds", List.of("bad-uuid")))) {
                    assertThat(client.callTool(new McpSchema.CallToolRequest("schema_probe", invalid)).isError()).isTrue();
                }
                int beforeWhitespace = calls.get();
                // schema가 놓치는 공백은 같은 공개 DTO의 Bean Validation이 거부한다.
                assertThat(client.callTool(new McpSchema.CallToolRequest("schema_probe", Map.of("sourceUrl", "   "))).isError())
                        .isTrue();
                assertThat(calls.get()).isEqualTo(beforeWhitespace + 1);
                var result = client.callTool(new McpSchema.CallToolRequest("schema_probe",
                        Map.of("sourceUrl", "https://example.com", "categoryIds", List.of("11111111-1111-4111-8111-111111111111"))));
                assertThat(result.isError()).isNotEqualTo(true);
                assertThat(mapper.<JsonNode>valueToTree(result.structuredContent())).isEqualTo(resource("fixtures/response-completed.json"));
                assertThat(new DefaultJsonSchemaValidator(mapper).validate(outputSchema, result.structuredContent()).valid()).isTrue();
                assertThat(calls.get()).isEqualTo(beforeWhitespace + 2);
                var nullableInput = new LinkedHashMap<String, Object>();
                nullableInput.put("sourceUrl", "https://example.com");
                nullableInput.put("title", null);
                nullableInput.put("memo", null);
                nullableInput.put("categoryIds", Arrays.asList((Object) null));
                var nullableResult = client.callTool(new McpSchema.CallToolRequest("schema_probe", nullableInput));
                assertThat(nullableResult.isError()).as(nullableResult.toString()).isNotEqualTo(true);
            } finally {
                server.removeTool("schema_probe");
            }
        }
        assertThat(server.listTools()).isEmpty();
    }

    @Test
    void nullableContainerConfigurationStillHonorsExplicitItemConstraint() {
        var schema = mapper.convertValue(generator.generateSchema(ConstrainedItems.class),
                new TypeReference<Map<String, Object>>() {});
        assertThat(new DefaultJsonSchemaValidator(mapper)
                .validate(schema, Map.of("ids", Arrays.asList((Object) null))).valid()).isFalse();
    }

    record ConstrainedItems(List<@NotNull UUID> ids) { }

    @Test
    void nativeTransportRejectsForeignHostOriginAndOversizedBody() throws Exception {
        // JDK HttpClient는 Host 재정의를 금지하므로 이 HTTP 경계만 raw socket으로 검증한다.
        try (var socket = new Socket("localhost", port)) {
            socket.setSoTimeout(5000);
            socket.getOutputStream().write(("POST /mcp HTTP/1.1\r\nHost: untrusted.example\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            var response = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            assertThat(response.readLine()).contains("421");
        }
        var client = HttpClient.newHttpClient();
        var foreign = client.send(HttpRequest.newBuilder(URI.create(baseUrl() + "/mcp"))
                .header("Origin", "https://untrusted.example").POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
        assertThat(foreign.statusCode()).isEqualTo(403);
        var oversized = client.send(HttpRequest.newBuilder(URI.create(baseUrl() + "/mcp"))
                .header("Accept", "application/json, text/event-stream").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("x".repeat(64 * 1024 + 1))).build(), HttpResponse.BodyHandlers.discarding());
        assertThat(oversized.statusCode()).isEqualTo(413);
    }

    @Test
    void statelessContextKeepsConcurrentUsersSeparateDespiteSharedSessionHeader() throws Exception {
        String firstUser = "11111111-1111-4111-8111-111111111111";
        String secondUser = "22222222-2222-4222-8222-222222222222";
        var entered = new java.util.concurrent.CountDownLatch(2);
        server.addTool(McpStatelessServerFeatures.SyncToolSpecification.builder()
                .tool(McpSchema.Tool.builder("principal_probe", Map.of("type", "object")).build())
                .callHandler((context, request) -> {
                    var principal = (com.java.bukae.security.mcp.McpRequestPrincipal) context.get(
                            com.java.bukae.security.mcp.McpRequestPrincipal.ATTRIBUTE);
                    entered.countDown();
                    try {
                        if (!entered.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("No concurrent peer");
                    } catch (InterruptedException error) { throw new IllegalStateException(error); }
                    return McpSchema.CallToolResult.builder().addTextContent(principal.userId().toString()).build();
                }).build());
        try (var first = probeClient(firstUser); var second = probeClient(secondUser);
             var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            first.initialize(); second.initialize();
            var a = executor.submit(() -> first.callTool(new McpSchema.CallToolRequest("principal_probe", Map.of())));
            var b = executor.submit(() -> second.callTool(new McpSchema.CallToolRequest("principal_probe", Map.of())));
            assertThat(((McpSchema.TextContent) a.get(10, java.util.concurrent.TimeUnit.SECONDS).content().getFirst()).text()).isEqualTo(firstUser);
            assertThat(((McpSchema.TextContent) b.get(10, java.util.concurrent.TimeUnit.SECONDS).content().getFirst()).text()).isEqualTo(secondUser);
        } finally { server.removeTool("principal_probe"); }
        assertThat(server.listTools()).isEmpty();
    }

    private io.modelcontextprotocol.client.McpSyncClient probeClient(String user) {
        return McpClient.sync(HttpClientStreamableHttpTransport.builder(baseUrl())
                .jsonMapper(new JacksonMcpJsonMapper(mapper)).endpoint("/mcp")
                .requestBuilder(HttpRequest.newBuilder().header("X-Test-User", user)
                        .header("Mcp-Session-Id", "same-untrusted-session"))
                .build()).requestTimeout(Duration.ofSeconds(10)).build();
    }

    private String baseUrl() { return "http://localhost:" + port; }
    private JsonNode resource(String path) throws Exception {
        try (var stream = getClass().getClassLoader().getResourceAsStream(PUBLIC_ROOT + path)) {
            return mapper.readTree(stream);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @Import(McpConfig.TransportConfiguration.class)
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class, WebMvcAutoConfiguration.class, JacksonAutoConfiguration.class,
            PropertyPlaceholderAutoConfiguration.class})
    static class TransportHarness {
        @org.springframework.context.annotation.Bean
        org.springframework.boot.web.servlet.FilterRegistrationBean<jakarta.servlet.Filter> testPrincipalFixture() {
            // Test-only upstream authentication fixture. Production never trusts these headers.
            jakarta.servlet.Filter filter = (request, response, chain) -> {
                String user = ((jakarta.servlet.http.HttpServletRequest) request).getHeader("X-Test-User");
                if (user != null) request.setAttribute(com.java.bukae.security.mcp.McpRequestPrincipal.ATTRIBUTE,
                        new com.java.bukae.security.mcp.McpRequestPrincipal(UUID.fromString(user), "client", UUID.randomUUID(),
                                "family-" + user, java.util.Set.of("reference:read")));
                chain.doFilter(request, response);
            };
            return new org.springframework.boot.web.servlet.FilterRegistrationBean<>(filter);
        }
    }
}
