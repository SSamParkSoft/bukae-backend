package com.java.bukae.security.mcp;

import com.java.bukae.user.service.auth.McpConnectionService;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import java.util.Set;
import java.util.UUID;

/** 서명 검증 이후에도 현재 계정/연결/family를 매 요청 재확인한다. 철회 결과를 캐시하지 않는다. */
public final class McpResourceAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {
    private final McpConnectionService connections;
    private final RegisteredClientRepository clients;
    private final JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();

    public McpResourceAuthenticationConverter(McpConnectionService connections, RegisteredClientRepository clients) {
        this.connections = connections;
        this.clients = clients;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        try {
            UUID userId = UUID.fromString(required(jwt, "sub"));
            UUID connectionId = UUID.fromString(required(jwt, "connection_id"));
            String family = required(jwt, "authorization_id");
            String clientId = required(jwt, "client_id");
            Set<String> scopes = scopes(jwt);
            var connection = connections.findActiveFamily(family);
            if (connection == null || !connection.id().equals(connectionId)
                    || !connection.userId().equals(userId)
                    || !connection.authorizationId().equals(family)
                    || !Set.of("reference:read").containsAll(scopes)
                    || !connection.scopes().containsAll(scopes)) throw invalidToken();
            // JWT client_id는 공개 ID, 연결은 SAS의 내부 registered-client ID를 저장한다.
            // 이 매핑까지 대조해야 다른 설치의 서명된 token도 연결을 빌려 쓸 수 없다.
            var client = clients.findById(connection.registeredClientId());
            if (client == null || !client.getClientId().equals(clientId)
                    || !client.getScopes().containsAll(scopes)) throw invalidToken();
            var authentication = new JwtAuthenticationToken(jwt, authorities.convert(jwt), userId.toString());
            authentication.setDetails(new McpRequestPrincipal(userId, clientId, connectionId, family, scopes));
            return authentication;
        } catch (RuntimeException error) {
            // DB 장애와 malformed claims도 인증 실패로 닫는다. 저장소 예외/토큰은 응답에 노출하지 않는다.
            throw invalidToken();
        }
    }

    private static Set<String> scopes(Jwt jwt) {
        Object value = jwt.getClaims().get("scope");
        // SAS emits its authorized Set as a JSON array; space-delimited OAuth scope strings
        // remain accepted. Validate element types before building authorities from either shape.
        java.util.Collection<?> values;
        if (value instanceof String text && !text.isBlank()) values = java.util.List.of(text.split(" "));
        else if (value instanceof java.util.Collection<?> collection) values = collection;
        else throw invalidToken();
        if (values.isEmpty()) throw invalidToken();
        var scopes = new java.util.HashSet<String>();
        for (Object scope : values) {
            if (!(scope instanceof String text) || text.isBlank()) throw invalidToken();
            scopes.add(text);
        }
        return Set.copyOf(scopes);
    }

    private static String required(Jwt jwt, String claim) {
        Object value = jwt.getClaims().get(claim);
        if (!(value instanceof String text) || text.isBlank()) throw invalidToken();
        return text;
    }

    private static OAuth2AuthenticationException invalidToken() {
        return new OAuth2AuthenticationException(new OAuth2Error("invalid_token"));
    }
}
