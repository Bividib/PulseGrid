package com.pulsegrid.controlplane.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestCorrelationFilter extends OncePerRequestFilter {
    private static final int MAX_REQUEST_ID_LENGTH = 100;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String supplied = request.getHeader(RequestCorrelation.HEADER);
        String requestId = valid(supplied) ? supplied : UUID.randomUUID().toString();
        request.setAttribute(RequestCorrelation.ATTRIBUTE, requestId);
        response.setHeader(RequestCorrelation.HEADER, requestId);
        try (MDC.MDCCloseable ignored = MDC.putCloseable("requestId", requestId)) {
            chain.doFilter(request, response);
        }
    }

    private boolean valid(String value) {
        return value != null && !value.isBlank() && value.length() <= MAX_REQUEST_ID_LENGTH
                && value.chars().allMatch(character -> character >= 33 && character <= 126);
    }
}
