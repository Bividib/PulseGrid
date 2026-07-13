package com.pulsegrid.controlplane.api;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicationErrorControllerTest {
    private final ApplicationErrorController controller = new ApplicationErrorController();

    @Test
    void browserErrorsRedirectToBrandedSignInErrorState() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept", "text/html,application/xhtml+xml");
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 500);
        request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/login/oauth2/code/google");
        MockHttpServletResponse response = new MockHttpServletResponse();

        ResponseEntity<ApiErrorResponse> result = controller.handleError(request, response);

        assertThat(result).isNull();
        assertThat(response.getRedirectedUrl()).isEqualTo("/#/signin?oauthError=unexpected_error");
    }

    @Test
    void apiErrorsUseTheSharedJsonEnvelope() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept", "application/json");
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 404);
        request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/api/missing");

        ResponseEntity<ApiErrorResponse> result = controller.handleError(request, new MockHttpServletResponse());

        assertThat(result).isNotNull();
        assertThat(result.getStatusCode().value()).isEqualTo(404);
        assertThat(result.getBody()).isNotNull();
        assertThat(result.getBody().code()).isEqualTo("resource.not_found");
    }
}
