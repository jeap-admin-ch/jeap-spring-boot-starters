package ch.admin.bit.jeap.security.resource.configuration;

import ch.admin.bit.jeap.security.resource.log.LoggingBearerTokenAuthenticationEntryPoint;
import ch.admin.bit.jeap.security.resource.properties.ResourceServerProperties;
import ch.admin.bit.jeap.security.resource.token.TokenConfiguration;
import ch.admin.bit.jeap.security.resource.validation.JeapJwtDecoderFactory;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.web.cors.CorsConfigurationSource;

import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Small HTTP wiring matrix; entrypoint response/logging combinations are covered without Spring. */
class BearerErrorDescriptionTest {
    private static final String SUPPRESS = "jeap.security.oauth2.resourceserver.suppress-error-description";
    private static final String LOG_FAILURE = "jeap.security.oauth2.resourceserver.log.authentication-failure.enabled";
    private static final RSAKey KEY = key();
    private static final RSAKey OTHER_KEY = key();

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MvcSecurityConfiguration.class))
            .withUserConfiguration(TestConfiguration.class)
            .withPropertyValues("spring.application.name=test-resource",
                    "jeap.security.oauth2.resourceserver.authorization-server.issuer=https://issuer.example.test");

    @ParameterizedTest
    @CsvSource({"default, false, malformed", "default, true, none", "true, false, algorithm",
            "true, true, expired", "false, false, signature", "false, true, malformed",
            "TRUE, on, signature"})
    void whenInvalidBearerToken_thenDescriptionFollowsConfiguration(String suppression, String logging, String kind) {
        var configured = runner.withPropertyValues(LOG_FAILURE + "=" + logging);
        if (!suppression.equals("default")) {
            configured = configured.withPropertyValues(SUPPRESS + "=" + suppression);
        }
        configured.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(JeapOauth2ResourceAuthenticationEntryPoint.class);
            assertThat(context.getBean(JeapOauth2ResourceAuthenticationEntryPoint.class))
                    .isInstanceOf(LoggingBearerTokenAuthenticationEntryPoint.class);
            var response = request(context.getBean(FilterChainProxy.class), token(kind));
            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getContentAsString()).isEmpty();
            assertThat(response.getHeader("WWW-Authenticate")).contains("Bearer", "error=\"invalid_token\"");
            if (suppression.equals("false")) {
                assertThat(response.getHeader("WWW-Authenticate")).contains("error_description=");
            } else {
                assertThat(response.getHeader("WWW-Authenticate")).doesNotContain("error_description");
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "valid"})
    void whenTokenMissingOrValid_thenDefaultAuthenticationBehaviorIsPreserved(String kind) {
        runner.run(context -> {
            var response = request(context.getBean(FilterChainProxy.class), kind.equals("missing") ? null : token(kind));
            if (kind.equals("missing")) {
                assertThat(response.getStatus()).isEqualTo(401);
                assertThat(response.getHeader("WWW-Authenticate")).startsWith("Bearer").doesNotContain("error_description");
            } else {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getContentAsString()).isEqualTo("authorized");
            }
        });
    }

    @ParameterizedTest
    @CsvSource({"default, false", "false, true"})
    void whenCustomEntrypointProvided_thenApplicationOverrideIsPreserved(String suppression, boolean logging) {
        var configured = runner.withUserConfiguration(CustomEntrypoint.class).withPropertyValues(LOG_FAILURE + "=" + logging);
        if (!suppression.equals("default")) {
            configured = configured.withPropertyValues(SUPPRESS + "=" + suppression);
        }
        configured.run(context -> {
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
        jwt.sign(new RSASSASigner(kind.equals("signature") ? OTHER_KEY : KEY));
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
