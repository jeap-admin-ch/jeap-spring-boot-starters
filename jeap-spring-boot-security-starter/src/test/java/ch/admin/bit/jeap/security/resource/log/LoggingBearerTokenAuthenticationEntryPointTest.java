package ch.admin.bit.jeap.security.resource.log;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.resource.BearerTokenError;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class LoggingBearerTokenAuthenticationEntryPointTest {
    private final Logger logger = (Logger) LoggerFactory.getLogger(LoggingBearerTokenAuthenticationEntryPoint.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private Level previousLevel;

    @BeforeEach
    void setUp() {
        previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(logs);
        logs.stop();
        logger.setLevel(previousLevel);
    }

    @ParameterizedTest
    @MethodSource("diagnostics")
    void whenAuthenticationFails_thenResponseAndStableLoggerFollowFlags(boolean logging, boolean suppression, String description) {
        var entrypointUnderTest = new LoggingBearerTokenAuthenticationEntryPoint(logging, suppression);
        var request = new MockHttpServletRequest("GET", "/api/protected");
        request.addHeader("Authorization", "Bearer credential-must-not-be-logged");
        var response = new MockHttpServletResponse();
        entrypointUnderTest.commence(request, response, new OAuth2AuthenticationException(
                new BearerTokenError("invalid_token", HttpStatus.UNAUTHORIZED, description, "https://example.test/errors")));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsByteArray()).isEmpty();
        assertThat(response.getHeader("WWW-Authenticate")).contains("Bearer", "error=\"invalid_token\"", "error_uri=\"https://example.test/errors\"");
        if (suppression) {
            assertThat(response.getHeader("WWW-Authenticate")).doesNotContain("error_description", description);
        } else {
            assertThat(response.getHeader("WWW-Authenticate")).contains("error_description=\"" + description + "\"");
        }
        if (logging || suppression) {
            assertThat(logs.list).singleElement().satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(logging ? Level.INFO : Level.DEBUG);
                assertThat(event.getLoggerName()).isEqualTo(LoggingBearerTokenAuthenticationEntryPoint.class.getName());
                assertThat(event.getFormattedMessage()).contains(description).doesNotContain("credential-must-not-be-logged", "Authorization");
            });
        } else {
            assertThat(logs.list).isEmpty();
        }
    }

    static Stream<Arguments> diagnostics() {
        return Stream.of(false, true).flatMap(logging -> Stream.of(false, true).flatMap(suppression ->
                Stream.of("Malformed token", "Unsupported algorithm of none", "Another algorithm expected",
                                "Jwt expired at 2026-01-01T00:00:00Z", "Invalid signature")
                        .map(description -> Arguments.of(logging, suppression, description))));
    }

    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"BAD_REQUEST", "UNAUTHORIZED", "FORBIDDEN"})
    void whenBearerErrorContainsProtocolFields_thenOnlyDescriptionIsRemoved(HttpStatus status) {
        var entrypointUnderTest = new LoggingBearerTokenAuthenticationEntryPoint(false, true);
        var response = new MockHttpServletResponse();
        entrypointUnderTest.commence(new MockHttpServletRequest(), response, new OAuth2AuthenticationException(
                new BearerTokenError("invalid_token", status, "internal diagnostic", "https://example.test/errors", "read")));
        assertThat(response.getStatus()).isEqualTo(status.value());
        assertThat(response.getHeader("WWW-Authenticate")).contains("error=\"invalid_token\"", "error_uri=\"https://example.test/errors\"", "scope=\"read\"")
                .doesNotContain("error_description", "internal diagnostic");
    }

    @Test
    void whenGenericOauthError_thenDescriptionIsSuppressed() {
        var entrypointUnderTest = new LoggingBearerTokenAuthenticationEntryPoint(false, true);
        var response = new MockHttpServletResponse();
        entrypointUnderTest.commence(new MockHttpServletRequest(), response, new OAuth2AuthenticationException(
                new OAuth2Error("invalid_request", "internal diagnostic", "https://example.test/errors")));
        assertThat(response.getHeader("WWW-Authenticate")).contains("error=\"invalid_request\"", "error_uri=\"https://example.test/errors\"")
                .doesNotContain("error_description");
        assertThat(logs.list).singleElement().satisfies(event -> assertThat(event.getFormattedMessage()).contains("internal diagnostic"));
    }

    @Test
    void whenTokenMissing_thenNoDiagnosticIsInvented() {
        var entrypointUnderTest = new LoggingBearerTokenAuthenticationEntryPoint(false, true);
        var response = new MockHttpServletResponse();
        entrypointUnderTest.commence(new MockHttpServletRequest(), response, new InsufficientAuthenticationException("Authentication required"));
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("WWW-Authenticate")).startsWith("Bearer").doesNotContain("error_description");
        assertThat(logs.list).isEmpty();
    }

    @Test
    void whenDescriptionMissing_thenNoDebugDiagnosticIsInvented() {
        var entrypointUnderTest = new LoggingBearerTokenAuthenticationEntryPoint(false, true);
        var response = new MockHttpServletResponse();
        entrypointUnderTest.commence(new MockHttpServletRequest(), response, new OAuth2AuthenticationException(new OAuth2Error("invalid_token")));
        assertThat(response.getHeader("WWW-Authenticate")).doesNotContain("error_description");
        assertThat(logs.list).isEmpty();
    }

    @Test
    void whenDebugLevelDisabled_thenSuppressedDiagnosticDoesNotAppearAtInfo() {
        logger.setLevel(Level.INFO);
        var entrypointUnderTest = new LoggingBearerTokenAuthenticationEntryPoint(false, true);
        var response = new MockHttpServletResponse();
        entrypointUnderTest.commence(new MockHttpServletRequest(), response, new OAuth2AuthenticationException(
                new OAuth2Error("invalid_token", "internal diagnostic", null)));
        assertThat(response.getHeader("WWW-Authenticate")).doesNotContain("error_description");
        assertThat(logs.list).isEmpty();
    }

    @Test
    void whenConstructedWithoutFlags_thenHistoricalExplicitUsageIsPreserved() {
        var entrypointUnderTest = new LoggingBearerTokenAuthenticationEntryPoint();
        var response = new MockHttpServletResponse();
        entrypointUnderTest.commence(new MockHttpServletRequest(), response, new OAuth2AuthenticationException(
                new OAuth2Error("invalid_token", "original diagnostic", null)));
        assertThat(response.getHeader("WWW-Authenticate")).contains("error_description=\"original diagnostic\"");
        assertThat(logs.list).singleElement().satisfies(event -> assertThat(event.getLevel()).isEqualTo(Level.INFO));
    }
}
