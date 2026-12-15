package ch.admin.bit.jeap.security.resource.token;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class JwtClientIdTest {

    // An empty value means that the claim is missing, '' means that the claim is present but empty.
    @ParameterizedTest
    @CsvSource({
            "from-client_id, from-azp, from-clientId, from-client_id",
            "from-client_id, from-azp,              , from-client_id",
            "from-client_id,         , from-clientId, from-client_id",
            "              , from-azp, from-clientId, from-azp",
            "              , from-azp,              , from-azp",
            "              ,         , from-clientId, from-clientId",
            "            '', from-azp,              , from-azp",
            "            '',       '',            '', ",
            "              ,         ,              , "
    })
    void readFromJwt_returnsFirstClientIdInOrderOfPrecedence(String clientIdClaim, String azpClaim, String legacyClientIdClaim, String expectedClientId) {
        Jwt jwt = createJwt(clientIdClaim, azpClaim, legacyClientIdClaim);

        assertThat(JwtClientId.readFromJwt(jwt)).isEqualTo(expectedClientId);
    }

    @Test
    void jeapAuthenticationToken_whenUserTokenWithAzpOnly_thenProvidesAndPrintsClientId() {
        JeapAuthenticationToken token = new JeapAuthenticationToken(createJwt(null, "test-client", null), Set.of(), Map.of(), List.of());

        assertThat(token.getClientId()).isEqualTo("test-client");
        assertThat(token).asString().contains("client (calling system): test-client,");
    }

    private static Jwt createJwt(String clientIdClaim, String azpClaim, String legacyClientIdClaim) {
        Jwt.Builder builder = Jwt.withTokenValue("dummy-value")
                .header("dummy-header", "dummy-value")
                .subject("test-subject")
                .claim(JeapAuthenticationContext.getContextJwtClaimName(), JeapAuthenticationContext.USER.name());
        addClaimIfPresent(builder, "client_id", clientIdClaim);
        addClaimIfPresent(builder, "azp", azpClaim);
        addClaimIfPresent(builder, "clientId", legacyClientIdClaim);
        return builder.build();
    }

    private static void addClaimIfPresent(Jwt.Builder builder, String name, String value) {
        if (value != null) {
            builder.claim(name, value);
        }
    }

}
