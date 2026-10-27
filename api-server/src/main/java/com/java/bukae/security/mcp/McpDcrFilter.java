package com.java.bukae.security.mcp;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.*;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;

/** 등록 전용 host/요청 크기/속도 경계. 원본 Forwarded 헤더는 신뢰하지 않는다. */
public final class McpDcrFilter extends OncePerRequestFilter {
    private final boolean enabled;
    private final String authority;
    private final int maxBodyBytes;
    private final int perIp;
    private final int global;
    private final Clock clock;
    private long window = Long.MIN_VALUE;
    private int requests;
    private final Cache<String, Counter> ips = Caffeine.newBuilder().maximumSize(1000)
            .expireAfterAccess(Duration.ofMinutes(2)).build();

    public McpDcrFilter(boolean enabled, String issuer, int maxBodyBytes, int perIp, int global, Clock clock) {
        if (maxBodyBytes < 1 || maxBodyBytes > 65536 || perIp < 1 || perIp > 10000 || global < 1 || global > 10000) throw new IllegalArgumentException("DCR limits must be within supported bounds");
        this.enabled = enabled;
        this.authority = enabled ? URI.create(issuer).getRawAuthority() : "";
        this.maxBodyBytes = maxBodyBytes;
        this.perIp = perIp;
        this.global = global;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Pragma", "no-cache");
        // Match the actual Host rather than caller-controlled forwarded host headers. The reverse
        // proxy must retain this authority; container trusted-proxy configuration owns remoteAddr.
        if (!enabled || !authority.equalsIgnoreCase(request.getHeader("Host"))) {
            response.setStatus(404); return;
        }
        if (!"POST".equals(request.getMethod())) {
            response.setHeader("Allow", "POST");
            error(response, 405, "invalid_client_metadata", "POST is required"); return;
        }
        if (!admit(request.getRemoteAddr())) {
            response.setHeader("Retry-After", Long.toString(60 - Math.floorMod(clock.instant().getEpochSecond(), 60)));
            error(response, 429, "temporarily_unavailable", "Registration rate limit reached"); return;
        }
        try {
            var type = MediaType.parseMediaType(request.getContentType() == null ? "" : request.getContentType());
            if (!MediaType.APPLICATION_JSON.isCompatibleWith(type)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException invalid) {
            error(response, 400, "invalid_client_metadata", "application/json is required"); return;
        }
        if (request.getContentLengthLong() > maxBodyBytes) {
            error(response, 400, "invalid_client_metadata", "Registration body is too large"); return;
        }
        byte[] body = request.getInputStream().readNBytes(maxBodyBytes + 1);
        if (body.length > maxBodyBytes) {
            error(response, 400, "invalid_client_metadata", "Registration body is too large"); return;
        }
        // Bound the stream before Jackson, including requests without Content-Length.
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override public ServletInputStream getInputStream() {
                var input = new ByteArrayInputStream(body);
                return new ServletInputStream() {
                    @Override public int read() { return input.read(); }
                    @Override public boolean isFinished() { return input.available() == 0; }
                    @Override public boolean isReady() { return true; }
                    @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException(); }
                };
            }
            @Override public BufferedReader getReader() { return new BufferedReader(new InputStreamReader(getInputStream(), java.nio.charset.StandardCharsets.UTF_8)); }
        }, response);
    }

    private synchronized boolean admit(String ip) {
        long minute = Math.floorDiv(clock.instant().getEpochSecond(), 60);
        if (window != minute) { window = minute; requests = 0; }
        if (requests >= global) return false;
        // Rejected IP attempts still count globally, bounding work and cache churn by hostile IPs.
        requests++;
        Counter counter = ips.get(ip, ignored -> new Counter());
        if (counter.minute != minute) { counter.minute = minute; counter.count = 0; }
        return ++counter.count <= perIp;
    }

    public static void error(HttpServletResponse response, int status, String error, String description) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + error + "\",\"error_description\":\"" + description + "\"}");
    }
    private static final class Counter { long minute = Long.MIN_VALUE; int count; }
}
