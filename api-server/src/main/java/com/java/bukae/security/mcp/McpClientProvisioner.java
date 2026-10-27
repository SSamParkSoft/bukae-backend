package com.java.bukae.security.mcp;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.server.authorization.client.*;
import org.springframework.util.Assert;

import java.security.SecureRandom;
import java.util.*;

/** 운영자가 설치마다 실행하는 도구. 스키마는 적용하지 않으며 secret은 최초 출력에서만 제공한다. */
public final class McpClientProvisioner {
    private McpClientProvisioner() {}

    public record Provisioned(RegisteredClient client, String secret) {}

    public static Provisioned create(String name, String redirect, String method) {
        Assert.isTrue(Set.of("client_secret_basic", "client_secret_post").contains(method),
                "Unsupported client authentication method");
        var issued = McpClientPolicy.create(name, Set.of(redirect), method,
                Set.of(AuthorizationGrantType.AUTHORIZATION_CODE, AuthorizationGrantType.REFRESH_TOKEN), false);
        return new Provisioned(issued.client(), issued.secret());
    }

    public static void validate(RegisteredClient client) {
        McpClientPolicy.validate(client);
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("keys")) {
            var jwk =
                    new com.nimbusds.jose.jwk.gen.RSAKeyGenerator(3072)
                            .keyID(UUID.randomUUID().toString())
                            .generate();
            byte[] encryption = new byte[32];
            new SecureRandom().nextBytes(encryption);
            System.out.println("MCP_AUTH_SIGNING_KEY_JWK=" + jwk.toJSONString());
            System.out.println(
                    "MCP_AUTH_ENCRYPTION_KEY=" + Base64.getEncoder().encodeToString(encryption));
            return;
        }
        if (args.length != 1 || !args[0].equals("client"))
            throw new IllegalArgumentException("Use keys or client");
        var issued =
                create(
                        required("MCP_PROVISION_CLIENT_NAME"),
                        required("MCP_PROVISION_REDIRECT_URI"),
                        required("MCP_PROVISION_AUTH_METHOD"));
        var dataSource =
                new DriverManagerDataSource(
                        required("MCP_PROVISION_JDBC_URL"),
                        required("MCP_PROVISION_DB_USER"),
                        required("MCP_PROVISION_DB_PASSWORD"));
        new JdbcRegisteredClientRepository(new JdbcTemplate(dataSource)).save(issued.client());
        System.out.println("client_id=" + issued.client().getClientId());
        System.out.println("client_secret=" + issued.secret());
    }

    private static String required(String name) {
        String value = System.getenv(name);
        Assert.hasText(value, "Missing environment variable: " + name);
        return value;
    }
}
