package com.pulsegrid.controlplane.api;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public final class RequestCorrelation {
    public static final String ATTRIBUTE = RequestCorrelation.class.getName() + ".requestId";
    public static final String HEADER = "X-Request-ID";

    private RequestCorrelation() {
    }

    public static String current() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            Object requestId = request.getAttribute(ATTRIBUTE);
            return requestId instanceof String value ? value : null;
        }
        return null;
    }
}
