package com.pulsegrid.controlplane.api;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Replaces Spring Boot's Whitelabel fallback with a safe browser redirect and
 * the same structured error envelope used by the REST API.
 */
@Controller
public class ApplicationErrorController implements org.springframework.boot.web.servlet.error.ErrorController {
    @RequestMapping("/error")
    @ResponseBody
    public ResponseEntity<ApiErrorResponse> handleError(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        int status = status(request);
        String originalPath = stringAttribute(request, RequestDispatcher.ERROR_REQUEST_URI);
        if (acceptsHtml(request) && (originalPath == null || !originalPath.startsWith("/api/"))) {
            String requestId = RequestCorrelation.current();
            String suffix = requestId == null ? "" : "&requestId="
                    + URLEncoder.encode(requestId, StandardCharsets.UTF_8);
            response.sendRedirect("/#/signin?oauthError=unexpected_error" + suffix);
            return null;
        }

        HttpStatus httpStatus = HttpStatus.resolve(status);
        String code = status == HttpStatus.NOT_FOUND.value() ? "resource.not_found" : "request.failed";
        String message = status == HttpStatus.NOT_FOUND.value()
                ? "The requested resource was not found."
                : "The request could not be completed.";
        return ResponseEntity.status(httpStatus == null ? HttpStatus.INTERNAL_SERVER_ERROR : httpStatus)
                .body(new ApiErrorResponse(code, message, Map.of()));
    }

    private int status(HttpServletRequest request) {
        Object value = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        return value instanceof Integer candidate && candidate >= 400 && candidate <= 599
                ? candidate
                : HttpStatus.INTERNAL_SERVER_ERROR.value();
    }

    private boolean acceptsHtml(HttpServletRequest request) {
        String accept = request.getHeader("Accept");
        return accept != null && MediaType.parseMediaTypes(accept).stream()
                .anyMatch(mediaType -> mediaType.isCompatibleWith(MediaType.TEXT_HTML));
    }

    private String stringAttribute(HttpServletRequest request, String name) {
        Object value = request.getAttribute(name);
        return value == null ? null : String.valueOf(value);
    }
}
