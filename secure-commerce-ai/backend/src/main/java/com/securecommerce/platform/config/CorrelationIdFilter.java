package com.securecommerce.platform.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Sprint 30 — Request Correlation ID & Structured Access Logging Filter.
 *
 * Validates inbound X-Correlation-Id (or generates a safe random ID), binds it to SLF4J MDC,
 * sets the X-Correlation-Id response header, and emits structured timing logs without secrets or PII.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String CORRELATION_HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";
    private static final Pattern SAFE_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{8,64}$");

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String inbound = request.getHeader(CORRELATION_HEADER);
        String correlationId = (inbound != null && SAFE_ID_PATTERN.matcher(inbound.trim()).matches())
                ? inbound.trim()
                : "corr-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        MDC.put(MDC_KEY, correlationId);
        response.setHeader(CORRELATION_HEADER, correlationId);

        long startNanos = System.nanoTime();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
            String path = request.getRequestURI();
            if (path != null && !path.endsWith("/actuator/health")) {
                log.info("event=HTTP_REQUEST correlationId={} method={} path={} status={} durationMs={}",
                        correlationId, request.getMethod(), path, response.getStatus(), durationMs);
            }
            MDC.remove(MDC_KEY);
        }
    }
}
