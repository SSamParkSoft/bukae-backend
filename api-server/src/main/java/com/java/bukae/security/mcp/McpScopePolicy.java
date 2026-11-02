package com.java.bukae.security.mcp;

import java.util.Set;

/** 등록 가능 권한과 실제 승인 권한의 공통 경계. 공개 flag는 기존 grant를 무효화하지 않는다. */
public final class McpScopePolicy {
    public static final String READ = "reference:read";
    public static final String CREATE = "reference:create";
    public static final Set<String> SUPPORTED = Set.of(READ, CREATE);

    private McpScopePolicy() {}

    public static boolean validGrant(Set<String> scopes) {
        return scopes != null && scopes.contains(READ) && SUPPORTED.containsAll(scopes);
    }

    public static Set<String> defaults(boolean createEnabled) {
        return createEnabled ? SUPPORTED : Set.of(READ);
    }

    public static String format(Set<String> scopes) {
        return scopes.stream().sorted().collect(java.util.stream.Collectors.joining(" "));
    }
}
