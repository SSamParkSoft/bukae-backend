package com.java.bukae.config;

import com.java.bukae.security.mcp.McpRequestLimitFilter;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class McpRequestLimitFilterTest {
    @Test
    void registrationRunsBeforeSecurityAndDoesNotTrustForwardedHeaders() throws Exception {
        var registration = new McpResourceSecurityConfig().mcpRequestLimitFilter(new RateLimitConfig(1, 1));
        assertThat(registration.getOrder()).isLessThan(SecurityProperties.DEFAULT_FILTER_ORDER);
        var filter = registration.getFilter();
        var downstream = mock(FilterChain.class);
        filter.doFilter(request("/mcp", "192.0.2.1"), new MockHttpServletResponse(), downstream);
        clearInvocations(downstream);
        var rejected = new MockHttpServletResponse();
        var forged = request("/oauth2/token", "192.0.2.1");
        forged.addHeader("X-Forwarded-For", "198.51.100.99");
        filter.doFilter(forged, rejected, downstream);
        assertThat(rejected.getStatus()).isEqualTo(429);
        assertThat(rejected.getHeader("Retry-After")).isEqualTo("1");
        assertThat(rejected.getContentAsByteArray()).hasSizeLessThan(256);
        verifyNoInteractions(downstream);
    }

    @Test
    void dedicatedEndpointsShareIpBudgetButWebAndGooglePathsRemainUnaffected() throws Exception {
        var filter = new McpRequestLimitFilter(new RateLimitConfig(1, 1));
        var downstream = mock(FilterChain.class);
        filter.doFilter(request("/mcp", "192.0.2.2"), new MockHttpServletResponse(), downstream);
        clearInvocations(downstream);
        for (String path : new String[]{"/mcp/child", "/mcp-auth/consent", "/mcp-auth",
                "/.well-known/oauth-authorization-server", "/.well-known/oauth-protected-resource/mcp",
                "/oauth2/authorize", "/oauth2/token", "/oauth2/revoke", "/oauth2/introspect", "/oauth2/jwks"}) {
            var response = new MockHttpServletResponse();
            filter.doFilter(request(path, "192.0.2.2"), response, downstream);
            assertThat(response.getStatus()).as(path).isEqualTo(429);
        }
        verifyNoInteractions(downstream);
        for (String path : new String[]{"/existing-http", "/oauth2/authorization/google", "/login/oauth2/code/google", "/mcp-other"}) {
            filter.doFilter(request(path, "192.0.2.2"), new MockHttpServletResponse(), downstream);
        }
        verify(downstream, times(4)).doFilter(any(), any());
        filter.doFilter(request("/mcp", "192.0.2.3"), new MockHttpServletResponse(), downstream);
        verify(downstream, times(5)).doFilter(any(), any());
    }

    private MockHttpServletRequest request(String path, String address) {
        var request = new MockHttpServletRequest("GET", path);
        request.setRemoteAddr(address);
        return request;
    }
}
