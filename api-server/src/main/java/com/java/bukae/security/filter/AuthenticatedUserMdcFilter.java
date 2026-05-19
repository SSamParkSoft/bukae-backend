package com.java.bukae.security.filter;

import com.java.bukae.common.constants.MdcConstants;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

public class AuthenticatedUserMdcFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof UserPrincipal principal) {
            MDC.put(MdcConstants.USER_EMAIL, principal.getEmail());
            MDC.put(MdcConstants.USER_ID, principal.getId().toString());
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MdcConstants.USER_EMAIL);
            MDC.remove(MdcConstants.USER_ID);
        }
    }
}
