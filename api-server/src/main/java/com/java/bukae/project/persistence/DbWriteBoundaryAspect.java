package com.java.bukae.project.persistence;

import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 100)
@RequiredArgsConstructor
public class DbWriteBoundaryAspect {
    private final DbWriteGate gate;

    @Around("@annotation(com.java.bukae.project.persistence.DbWriteBoundary)")
    public Object bound(ProceedingJoinPoint invocation) throws Throwable {
        try (DbWriteGate.Lease ignored = gate.enter()) {
            return invocation.proceed();
        }
    }
}
