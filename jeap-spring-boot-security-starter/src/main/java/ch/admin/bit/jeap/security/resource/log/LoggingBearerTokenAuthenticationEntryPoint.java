package ch.admin.bit.jeap.security.resource.log;

import ch.admin.bit.jeap.security.resource.configuration.JeapOauth2ResourceAuthenticationEntryPoint;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.resource.BearerTokenError;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.util.StringUtils;

@Slf4j
public class LoggingBearerTokenAuthenticationEntryPoint implements JeapOauth2ResourceAuthenticationEntryPoint {

    private final BearerTokenAuthenticationEntryPoint bearerTokenAuthenticationEntryPoint = new BearerTokenAuthenticationEntryPoint();
    private final boolean logAuthenticationFailure;
    private final boolean suppressErrorDescription;

    /** Retains the historical behavior for applications explicitly constructing this entry point. */
    public LoggingBearerTokenAuthenticationEntryPoint() {
        this(true, false);
    }

    public LoggingBearerTokenAuthenticationEntryPoint(boolean logAuthenticationFailure, boolean suppressErrorDescription) {
        this.logAuthenticationFailure = logAuthenticationFailure;
        this.suppressErrorDescription = suppressErrorDescription;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException authException) {
        if (logAuthenticationFailure) {
            log.info("Authentication failure on request path '{}' : '{}'.", request.getRequestURI(), authException.getMessage());
        }
        AuthenticationException responseException = suppressErrorDescription
                ? withoutErrorDescription(authException) : authException;
        bearerTokenAuthenticationEntryPoint.commence(request, response, responseException);
    }

    private AuthenticationException withoutErrorDescription(AuthenticationException exception) {
        if (!(exception instanceof OAuth2AuthenticationException oauthException)) {
            return exception;
        }
        OAuth2Error error = oauthException.getError();
        if (!logAuthenticationFailure && StringUtils.hasText(error.getDescription())) {
            log.debug("Suppressed error_description: {}", error.getDescription());
        }
        OAuth2Error publicError = error instanceof BearerTokenError bearerError
                ? new BearerTokenError(error.getErrorCode(), bearerError.getHttpStatus(), null, error.getUri(), bearerError.getScope())
                : new OAuth2Error(error.getErrorCode(), null, error.getUri());
        return new OAuth2AuthenticationException(publicError);
    }
}
