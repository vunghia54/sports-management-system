package com.sports.management.gateway.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.UUID;

/**
 * Gateway sinh hoac giu nguyen ma theo doi X-Correlation-Id / X-Request-Id cho moi request
 * va truyen dong nhat xuong toan bo cac microservice phia sau.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String CORRELATION_HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "requestId";

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String incoming = request.getHeader(CORRELATION_HEADER);
        if (!isValidTraceId(incoming)) {
            incoming = request.getHeader(HEADER);
        }
        final String traceId = isValidTraceId(incoming) ? incoming : UUID.randomUUID().toString();
        MDC.put(MDC_KEY, traceId);
        response.setHeader(HEADER, traceId);
        response.setHeader(CORRELATION_HEADER, traceId);

        HttpServletRequest wrapped = new HttpServletRequestWrapper(request) {
            @Override
            public String getHeader(String name) {
                if (HEADER.equalsIgnoreCase(name) || CORRELATION_HEADER.equalsIgnoreCase(name)) {
                    return traceId;
                }
                return super.getHeader(name);
            }

            @Override
            public Enumeration<String> getHeaders(String name) {
                if (HEADER.equalsIgnoreCase(name) || CORRELATION_HEADER.equalsIgnoreCase(name)) {
                    return Collections.enumeration(List.of(traceId));
                }
                return super.getHeaders(name);
            }

            @Override
            public Enumeration<String> getHeaderNames() {
                List<String> names = new ArrayList<>();
                Enumeration<String> original = super.getHeaderNames();
                boolean hasReq = false;
                boolean hasCorr = false;
                while (original != null && original.hasMoreElements()) {
                    String headerName = original.nextElement();
                    if (HEADER.equalsIgnoreCase(headerName)) hasReq = true;
                    if (CORRELATION_HEADER.equalsIgnoreCase(headerName)) hasCorr = true;
                    names.add(headerName);
                }
                if (!hasReq) names.add(HEADER);
                if (!hasCorr) names.add(CORRELATION_HEADER);
                return Collections.enumeration(names);
            }
        };
        try {
            filterChain.doFilter(wrapped, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    private static boolean isValidTraceId(String value) {
        return value != null && !value.isBlank() && value.length() <= 64 && value.matches("[A-Za-z0-9._-]+");
    }
}
