package com.java.bukae.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Objects;
import java.util.Optional;

@Configuration
@EnableJpaAuditing(auditorAwareRef = "auditorProvider") // AuditorAware 빈 이름 지정
public class JpaConfig {

    /**
     * [JPA Auditing 설정]
     * <p>
     * 엔티티 생성/수정 시 '누가(Who)' 했는지 자동으로 값을 채워주는 설정입니다.
     * (@CreatedBy, @LastModifiedBy 어노테이션이 붙은 필드에 적용됨)
     * </p>
     */
    @Bean
    public AuditorAware<String> auditorProvider() {
        return new AuditorAware<>() {
            @Override
            @org.springframework.lang.NonNull
            public Optional<String> getCurrentAuditor() {
                Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

                // 인증 정보가 없거나, 익명 사용자(로그인 안 함)인 경우 null 처리
                if (authentication == null ||
                        !authentication.isAuthenticated() ||
                        "anonymousUser".equals(authentication.getPrincipal())) {
                    return Objects.requireNonNull(Optional.empty());
                }

                // 인증된 사용자의 Name(ID or Email) 반환
                return Objects.requireNonNull(Optional.ofNullable(authentication.getName()));
            }
        };
    }
}