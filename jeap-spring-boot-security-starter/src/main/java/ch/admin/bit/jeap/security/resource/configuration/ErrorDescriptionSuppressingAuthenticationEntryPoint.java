package ch.admin.bit.jeap.security.resource.configuration;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.resource.BearerTokenError;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;

/** Omits validation diagnostics while retaining Spring's Bearer challenge and error status. */
@RequiredArgsConstructor
@Slf4j
class ErrorDescriptionSuppressingAuthenticationEntryPoint implements JeapOauth2ResourceAuthenticationEntryPoint {
    private final BearerTokenAuthenticationEntryPoint delegate = new BearerTokenAuthenticationEntryPoint();
    private final boolean logAuthenticationFailure;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException exception) {
        if (logAuthenticationFailure) {
            log.info("Authentication failure on request path '{}' : '{}'.", request.getRequestURI(), exception.getMessage());
        }
        AuthenticationException publicException = exception;
        if (exception instanceof OAuth2AuthenticationException oauthException) {
            OAuth2Error error = oauthException.getError();
            OAuth2Error publicError = error instanceof BearerTokenError bearerError
                    ? new BearerTokenError(error.getErrorCode(), bearerError.getHttpStatus(), null, error.getUri(), bearerError.getScope())
                    : new OAuth2Error(error.getErrorCode(), null, error.getUri());
            publicException = new OAuth2AuthenticationException(publicError);
        }
        delegate.commence(request, response, publicException);
    }
}
