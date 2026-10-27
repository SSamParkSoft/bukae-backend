package com.java.bukae.security.mcp;

import java.util.Set;

/** 동적 앱 이름은 인증 증명이 아니므로 callback 정책에서 정한 표시명만 사용한다. */
public final class McpDcrRedirectPolicy {
    public static final String CHATGPT = "https://chatgpt.com/connector_platform_oauth_redirect";
    public static final String CLAUDE = "https://claude.ai/api/mcp/auth_callback";

    private McpDcrRedirectPolicy() {}

    public static String validate(Set<String> redirects) {
        if (redirects == null || redirects.isEmpty() || redirects.size() > 4)
            throw new IllegalArgumentException("One to four supported callbacks are required");
        if (redirects.equals(Set.of(CHATGPT))) return "ChatGPT (dynamic registration)";
        if (redirects.equals(Set.of(CLAUDE))) return "Claude (dynamic registration)";
        throw new IllegalArgumentException("Unsupported or mixed application callbacks");
    }
}
