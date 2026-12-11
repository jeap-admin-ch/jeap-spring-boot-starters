package ch.admin.bit.jeap.security.resource.configuration;

import ch.admin.bit.jeap.security.resource.log.LoggingBearerTokenAuthenticationEntryPoint;
import ch.admin.bit.jeap.security.resource.properties.ResourceServerProperties;
import ch.admin.bit.jeap.security.resource.token.TokenConfiguration;
import ch.admin.bit.jeap.security.resource.validation.JeapJwtDecoderFactory;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.BearerTokenError;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.web.cors.CorsConfigurationSource;

import java.time.Instant;
import java.util.Date;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BearerErrorDescriptionTest {
    private static final String SUPPRESS = "jeap.security.oauth2.resourceserver.suppress-error-description";
    private static final String LOG_FAILURE = "jeap.security.oauth2.resourceserver.log.authentication-failure.enabled";
    private static final RSAKey KEY = key();

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MvcSecurityConfiguration.class))
            .withUserConfiguration(TestConfiguration.class)
            .withPropertyValues("spring.application.name=test-resource",
                    "jeap.security.oauth2.resourceserver.authorization-server.issuer=https://issuer.example.test");

    @ParameterizedTest
    @MethodSource("invalidTokens")
    void whenInvalidBearerToken_thenDescriptionFollowsConfiguration(String suppression, boolean logging, String kind) {
        boolean suppressErrorDescription = !suppression.equals("false");
        var configured = runner.withPropertyValues(LOG_FAILURE + "=" + logging);
        if (!suppression.equals("default")) {
            configured = configured.withPropertyValues(SUPPRESS + "=" + suppression);
        }
        configured.run(context -> {
            assertThat(context).hasNotFailed();
            Logger logger = (Logger) LoggerFactory.getLogger(suppressErrorDescription
                    ? ErrorDescriptionSuppressingAuthenticationEntryPoint.class : LoggingBearerTokenAuthenticationEntryPoint.class);
            var logs = new ListAppender<ILoggingEvent>();
            logs.start();
            logger.addAppender(logs);
            try {
                MockHttpServletResponse response = request(context.getBean(FilterChainProxy.class), token(kind));
                assertThat(response.getStatus()).as(kind).isEqualTo(401);
                assertThat(response.getContentAsString()).isEmpty();
                assertThat(response.getHeader("WWW-Authenticate")).contains("Bearer", "error=\"invalid_token\"");
                if (suppressErrorDescription) {
                    assertThat(response.getHeader("WWW-Authenticate")).doesNotContain("error_description");
                } else {
                    assertThat(response.getHeader("WWW-Authenticate")).contains("error_description=");
                }
                if (logging) {
                    assertThat(logs.list).singleElement().satisfies(event ->
                            assertThat(event.getFormattedMessage()).contains(switch (kind) {
                                case "malformed" -> "Malformed token";
                                case "none" -> "Unsupported algorithm";
                                case "algorithm" -> "Another algorithm expected";
                                case "expired" -> "Jwt expired";
                                default -> "Invalid signature";
                            }));
                } else {
                    assertThat(logs.list).isEmpty();
                }
            } finally {
                logger.detachAppender(logs);
                logs.stop();
            }
        });
    }

    static Stream<Arguments> invalidTokens() {
        return Stream.of("true", "false", "default").flatMap(suppression ->
                Stream.of(false, true).flatMap(logging ->
                        Stream.of("malformed", "none", "algorithm", "expired", "signature")
                                .map(kind -> Arguments.of(suppression, logging, kind))));
    }

    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"BAD_REQUEST", "UNAUTHORIZED", "FORBIDDEN"})
    void commence_whenBearerErrorHasProtocolFields_thenOnlyDescriptionIsRemoved(HttpStatus status) {
        var error = new BearerTokenError("invalid_token", status, "internal diagnostic",
                "https://example.test/bearer-errors", "read");
        var response = new MockHttpServletResponse();
        new ErrorDescriptionSuppressingAuthenticationEntryPoint(false).commence(new MockHttpServletRequest(), response,
                new OAuth2AuthenticationException(error));
        assertThat(response.getStatus()).isEqualTo(status.value());
        assertThat(response.getHeader("WWW-Authenticate"))
                .contains("Bearer", "error=\"invalid_token\"", "error_uri=\"https://example.test/bearer-errors\"", "scope=\"read\"")
                .doesNotContain("error_description", "internal diagnostic");
    }

    @ParameterizedTest
    @CsvSource({"true, false", "true, true", "false, false", "false, true"})
    void whenTokenMissing_thenExistingChallengeIsPreserved(boolean suppression, boolean logging) {
        runner.withPropertyValues(SUPPRESS + "=" + suppression, LOG_FAILURE + "=" + logging).run(context -> {
            var chain = context.getBean(FilterChainProxy.class);
            var missing = request(chain, null);
            assertThat(missing.getStatus()).isEqualTo(401);
            assertThat(missing.getHeader("WWW-Authenticate")).startsWith("Bearer").doesNotContain("error_description");
        });
    }

    @ParameterizedTest
    @CsvSource({"true, false", "true, true", "false, false", "false, true"})
    void whenTokenValid_thenAuthenticationSucceeds(boolean suppression, boolean logging) {
        runner.withPropertyValues(SUPPRESS + "=" + suppression, LOG_FAILURE + "=" + logging).run(context ->
                assertThat(request(context.getBean(FilterChainProxy.class), token("valid")).getStatus()).isEqualTo(200));
    }

    @ParameterizedTest
    @CsvSource({"true, false", "true, true", "false, false", "false, true"})
    void whenCustomEntrypointProvided_thenApplicationOverrideIsPreserved(boolean suppression, boolean logging) {
        runner.withUserConfiguration(CustomEntrypoint.class)
                .withPropertyValues(SUPPRESS + "=" + suppression, LOG_FAILURE + "=" + logging).run(context -> {
                    assertThat(context).hasSingleBean(JeapOauth2ResourceAuthenticationEntryPoint.class);
                    assertThat(request(context.getBean(FilterChainProxy.class), "not-a-jwt").getHeader("Custom-Challenge"))
                            .isEqualTo("application-owned");
                });
    }

    private static MockHttpServletResponse request(FilterChainProxy chain, String token) throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/protected");
        request.setServletPath("/api/protected");
        if (token != null) {
            request.addHeader("Authorization", "Bearer " + token);
        }
        var response = new MockHttpServletResponse();
        chain.doFilter(request, response, (req, res) -> res.getWriter().write("authorized"));
        return response;
    }

    private static String token(String kind) throws Exception {
        if (kind.equals("malformed")) {
            return "not-a-jwt";
        }
        var claims = new JWTClaimsSet.Builder().subject("test-user").claim("ctx", "user")
                .expirationTime(Date.from(Instant.now().plusSeconds(kind.equals("expired") ? -300 : 300))).build();
        if (kind.equals("none")) {
            return new PlainJWT(claims).serialize();
        }
        var jwt = new SignedJWT(new JWSHeader(kind.equals("algorithm") ? JWSAlgorithm.RS512 : JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner(kind.equals("signature") ? key() : KEY));
        return jwt.serialize();
    }

    private static RSAKey key() {
        try {
            return new RSAKeyGenerator(2048).generate();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ResourceServerProperties.class)
    @Import(TokenConfiguration.class)
    static class TestConfiguration {
        @Bean
        CorsConfigurationSource corsConfigurationSource() {
            return request -> null;
        }

        @Bean
        @Primary
        JeapJwtDecoderFactory localTrustSource() throws Exception {
            var factory = mock(JeapJwtDecoderFactory.class);
            when(factory.createJwtDecoder()).thenReturn(NimbusJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build());
            return factory;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomEntrypoint {
        @Bean
        JeapOauth2ResourceAuthenticationEntryPoint applicationEntrypoint() {
            return (request, response, exception) -> {
                response.setStatus(401);
                response.setHeader("Custom-Challenge", "application-owned");
            };
        }
    }
}
