package com.java.bukae.security.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import java.util.LinkedHashSet;
import java.util.Set;

/** RFC7591 생략 기본값을 적용하며 외부 메타데이터나 요청한 비밀 값은 채택하지 않는다. */
public record McpDcrRequest(String name, Set<String> redirects, String method,
        Set<AuthorizationGrantType> grants, Set<String> scopes) {
    public static McpDcrRequest parse(JsonNode json) {
        return parse(json, false);
    }

    public static McpDcrRequest parse(JsonNode json, boolean createEnabled) {
        if (json == null || !json.isObject()) throw invalid("JSON object is required");
        var redirects = strings(json, "redirect_uris", null);
        String name;
        try { name = McpDcrRedirectPolicy.validate(redirects); }
        catch (IllegalArgumentException error) { throw new Invalid("invalid_redirect_uri", error.getMessage()); }
        if (json.has("client_name")) {
            String requested = text(json, "client_name");
            if (requested.isBlank() || requested.length() > 200) throw invalid("Invalid client_name");
        }
        String method = json.has("token_endpoint_auth_method") ? text(json, "token_endpoint_auth_method") : "client_secret_basic";
        if (!Set.of("none", "client_secret_basic", "client_secret_post").contains(method))
            throw invalid("Unsupported token_endpoint_auth_method");
        Set<String> grantNames = strings(json, "grant_types", Set.of("authorization_code"));
        if (!grantNames.contains("authorization_code") || !Set.of("authorization_code", "refresh_token").containsAll(grantNames))
            throw invalid("Only authorization_code and optional refresh_token are supported");
        if (!strings(json, "response_types", Set.of("code")).equals(Set.of("code")))
            throw invalid("Only code response_type is supported");
        Set<String> scopes = McpScopePolicy.defaults(createEnabled);
        if (json.has("scope")) {
            String requested = text(json, "scope");
            scopes = Set.copyOf(java.util.Arrays.asList(requested.split(" ", -1)));
            if (!McpScopePolicy.validGrant(scopes)) throw invalid("Unsupported MCP scope set");
        }
        var grants = new LinkedHashSet<AuthorizationGrantType>();
        grantNames.forEach(value -> grants.add(new AuthorizationGrantType(value)));
        // URL/name/logo extension fields are never fetched or trusted as verified app identity.
        return new McpDcrRequest(name, Set.copyOf(redirects), method, Set.copyOf(grants), scopes);
    }

    private static String text(JsonNode json, String field) {
        var value = json.get(field);
        if (value == null || !value.isTextual()) throw invalid("Invalid " + field);
        return value.textValue();
    }

    private static Set<String> strings(JsonNode json, String field, Set<String> defaults) {
        if (!json.has(field)) {
            if (defaults != null) return defaults;
            throw new Invalid("invalid_redirect_uri", "redirect_uris is required");
        }
        var array = json.get(field);
        if (!array.isArray() || array.isEmpty() || array.size() > 4) throw invalid("Invalid " + field);
        var values = new LinkedHashSet<String>();
        for (var value : array) {
            if (!value.isTextual() || value.textValue().isBlank() || !values.add(value.textValue()))
                throw invalid("Invalid " + field);
        }
        return values;
    }

    private static Invalid invalid(String message) { return new Invalid("invalid_client_metadata", message); }
    public static final class Invalid extends IllegalArgumentException {
        private final String error;
        public Invalid(String error, String description) { super(description); this.error = error; }
        public String error() { return error; }
    }
}
