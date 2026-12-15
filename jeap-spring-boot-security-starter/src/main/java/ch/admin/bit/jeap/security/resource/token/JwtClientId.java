package ch.admin.bit.jeap.security.resource.token;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * Reads the id of the client that requested an access token from the token's claims. Which claim carries the client id
 * depends on the authorization server and the grant type, therefore several claims are considered.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class JwtClientId {

    /**
     * The claims that can carry the client id, in order of precedence:
     * <ul>
     *     <li>client_id: standard claim for access tokens (RFC 9068), set by Keycloak for service accounts only</li>
     *     <li>azp: OpenID Connect 'authorized party', set by Keycloak on all access tokens</li>
     *     <li>clientId: legacy claim, set by older Keycloak versions for service accounts only</li>
     * </ul>
     */
    private static final List<String> CLIENT_ID_CLAIM_NAMES = List.of("client_id", "azp", "clientId");

    /**
     * Read the client id from the given token.
     *
     * @param jwt The token
     * @return The client id or <code>null</code> if none of the considered claims specifies a client id.
     */
    public static String readFromJwt(Jwt jwt) {
        return CLIENT_ID_CLAIM_NAMES.stream()
                .map(jwt::getClaimAsString)
                .filter(StringUtils::hasText)
                .findFirst()
                .orElse(null);
    }

}
