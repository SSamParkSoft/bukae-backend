package com.java.bukae.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RateLimitFilterTest {

    @Test
    void doFilter_shouldPassWhenBucketHasCapacity() throws Exception {
        RateLimitConfig rateLimitConfig = mock(RateLimitConfig.class);
        when(rateLimitConfig.resolveBucket()).thenReturn(oneTokenBucket());
        RateLimitFilter filter = new RateLimitFilter(rateLimitConfig, objectMapper());
        MockHttpServletRequest request = request();
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void doFilter_shouldReturn429WhenBucketIsExhausted() throws Exception {
        RateLimitConfig rateLimitConfig = mock(RateLimitConfig.class);
        when(rateLimitConfig.resolveBucket()).thenReturn(oneTokenBucket());
        RateLimitFilter filter = new RateLimitFilter(rateLimitConfig, objectMapper());
        MockHttpServletRequest request = request();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, new MockHttpServletResponse(), chain);
        MockHttpServletResponse rejectedResponse = new MockHttpServletResponse();
        filter.doFilter(request, rejectedResponse, chain);

        assertThat(rejectedResponse.getStatus()).isEqualTo(429);
        assertThat(rejectedResponse.getContentAsString()).contains("\"code\":\"C504\"");
        verify(chain, times(1)).doFilter(org.mockito.ArgumentMatchers.eq(request), org.mockito.ArgumentMatchers.any());
        verify(chain, never()).doFilter(request, rejectedResponse);
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/projects");
        request.setRemoteAddr("203.0.113.10");
        return request;
    }

    private Bucket oneTokenBucket() {
        Bandwidth limit = Bandwidth.builder()
                .capacity(1)
                .refillGreedy(1, Duration.ofHours(1))
                .build();
        return Bucket.builder().addLimit(limit).build();
    }

    private ObjectMapper objectMapper() {
        return new ObjectMapper().registerModule(new JavaTimeModule());
    }
}
