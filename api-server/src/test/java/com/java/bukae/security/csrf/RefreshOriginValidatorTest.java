package com.java.bukae.security.csrf;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefreshOriginValidatorTest {

    private RefreshOriginValidator validator;

    @BeforeEach
    void setUp() {
        validator = new RefreshOriginValidator();
        ReflectionTestUtils.setField(validator, "enabled", true);
        ReflectionTestUtils.setField(validator, "allowMissing", false);
        ReflectionTestUtils.setField(validator, "allowedOrigins",
                List.of("http://localhost:3000", "https://www.bukae.co.kr"));
    }

    @Test
    void validate_shouldAllowConfiguredOrigin() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Origin", "http://localhost:3000");

        assertThatCode(() -> validator.validate(request)).doesNotThrowAnyException();
    }

    @Test
    void validate_shouldAllowConfiguredRefererOrigin() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Referer", "https://www.bukae.co.kr/projects/1");

        assertThatCode(() -> validator.validate(request)).doesNotThrowAnyException();
    }

    @Test
    void validate_shouldRejectMissingOriginByDefault() {
        MockHttpServletRequest request = new MockHttpServletRequest();

        assertThatThrownBy(() -> validator.validate(request))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED));
    }

    @Test
    void validate_shouldRejectUntrustedOrigin() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Origin", "https://evil.example");

        assertThatThrownBy(() -> validator.validate(request))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED));
    }
}
