package com.java.bukae.feedback;

import com.java.bukae.security.principal.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class FeedbackControllerTest {
    private final UUID owner = UUID.randomUUID();
    private final UUID key = UUID.randomUUID();
    private final FeedbackQueue queue = mock();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var beans = new StaticListableBeanFactory();
        beans.addBean("queue", queue);
        ObjectProvider<FeedbackQueue> provider = beans.getBeanProvider(FeedbackQueue.class);
        mvc = MockMvcBuilders.standaloneSetup(new FeedbackController(provider))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
        var principal = UserPrincipal.createFromToken(owner, "", List.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    @AfterEach
    void clearPrincipal() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void accountSwitchAndUnsignedRequestsCannotEnqueue() throws Exception {
        mvc.perform(submission(UUID.randomUUID())).andExpect(status().isForbidden());
        SecurityContextHolder.clearContext();
        mvc.perform(submission(owner)).andExpect(status().isUnauthorized());
        verifyNoInteractions(queue);
    }

    @Test
    void validatesBeforeAcceptAndPreservesRetrySignal() throws Exception {
        mvc.perform(submission(owner).content("{}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.category").exists());
        verifyNoInteractions(queue);
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE)).when(queue).accept(any());
        mvc.perform(submission(owner)).andExpect(status().isServiceUnavailable()).andExpect(header().exists("Retry-After"));
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT)).when(queue).accept(any());
        mvc.perform(submission(owner)).andExpect(status().isConflict());
    }

    private MockHttpServletRequestBuilder submission(UUID storedOwner) {
        return post("/api/v1/feedback").header("X-Feedback-Owner-Id", storedOwner)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"category":"BUG","areas":["PLANNING"],"sourcePage":"HOME"}
                        """);
    }
}
