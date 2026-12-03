package com.sports.management.notification.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Gan ma theo doi X-Correlation-Id / X-Request-Id vao MDC va ghi nhan thoi gian xu ly (ms)
 * cho moi API request (canh bao SLOW_REQUEST khi vuot nguong 1000ms), khong ghi du lieu nhay cam.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);

    public static final String HEADER = "X-Request-Id";
    public static final String CORRELATION_HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "requestId";
    private static final long SLOW_THRESHOLD_MS = 1000L;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String incoming = request.getHeader(CORRELATION_HEADER);
        if (!isValidTraceId(incoming)) {
            incoming = request.getHeader(HEADER);
        }
        String traceId = isValidTraceId(incoming) ? incoming : UUID.randomUUID().toString();
        MDC.put(MDC_KEY, traceId);
        response.setHeader(HEADER, traceId);
        response.setHeader(CORRELATION_HEADER, traceId);

        long startedAt = System.nanoTime();
        try {
            filterChain.doFilter(request, response);
        } finally {
            String uri = request.getRequestURI();
            if (uri != null && uri.startsWith("/api/")) {
                long durationMs = (System.nanoTime() - startedAt) / 1_000_000L;
                int status = response.getStatus();
                if (durationMs >= SLOW_THRESHOLD_MS) {
                    log.warn("[SLOW_REQUEST] method={} uri={} status={} durationMs={}",
                            request.getMethod(), uri, status, durationMs);
                } else {
                    log.info("[API_TRACE] method={} uri={} status={} durationMs={}",
                            request.getMethod(), uri, status, durationMs);
                }
            }
            MDC.remove(MDC_KEY);
        }
    }

    private static boolean isValidTraceId(String value) {
        return value != null && !value.isBlank() && value.length() <= 64 && value.matches("[A-Za-z0-9._-]+");
    }
}
