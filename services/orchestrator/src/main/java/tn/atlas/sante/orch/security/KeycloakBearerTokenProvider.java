package tn.atlas.sante.orch.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.Map;

@Component
public class KeycloakBearerTokenProvider {

    private final RestClient restClient;
    private final String tokenUrl;
    private final String clientId;
    private final String clientSecret;
    private final String fallbackServiceToken;
    private volatile ServiceToken cachedServiceToken;

    public KeycloakBearerTokenProvider(
            @Value("${clients.token-url:}") String tokenUrl,
            @Value("${clients.service-client-id:}") String clientId,
            @Value("${clients.service-client-secret:}") String clientSecret,
            @Value("${clients.service-token:}") String fallbackServiceToken) {
        this.restClient = RestClient.builder().build();
        this.tokenUrl = tokenUrl;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.fallbackServiceToken = fallbackServiceToken;
    }

    public String currentToken() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            return jwtAuthentication.getToken().getTokenValue();
        }
        if (!fallbackServiceToken.isBlank()) {
            return fallbackServiceToken;
        }
        return serviceToken();
    }

    private String serviceToken() {
        ServiceToken current = cachedServiceToken;
        if (current != null && current.expiresAt().isAfter(Instant.now().plusSeconds(30))) {
            return current.value();
        }
        synchronized (this) {
            current = cachedServiceToken;
            if (current != null && current.expiresAt().isAfter(Instant.now().plusSeconds(30))) {
                return current.value();
            }
            if (tokenUrl.isBlank() || clientId.isBlank() || clientSecret.isBlank()) {
                throw new IllegalStateException(
                        "Keycloak service-account credentials are required for background workflows");
            }
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "client_credentials");
            form.add("client_id", clientId);
            form.add("client_secret", clientSecret);
            try {
                Map<?, ?> response = restClient.post()
                        .uri(tokenUrl)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .body(form)
                        .retrieve()
                        .body(Map.class);
                if (response == null
                        || !(response.get("access_token") instanceof String accessToken)
                        || !(response.get("expires_in") instanceof Number expiresIn)) {
                    throw new IllegalStateException("Keycloak returned an invalid service-account token response");
                }
                cachedServiceToken = new ServiceToken(accessToken, Instant.now().plusSeconds(expiresIn.longValue()));
                return accessToken;
            } catch (RestClientException exception) {
                throw new IllegalStateException("Unable to obtain a Keycloak service-account token", exception);
            }
        }
    }

    private record ServiceToken(String value, Instant expiresAt) {
    }
}
