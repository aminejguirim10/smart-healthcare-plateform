package tn.atlas.sante.gateway.config;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.authorization.AuthorizationContext;

@Configuration
public class KeycloakSecurityConfig {

    @Bean
    ReactiveJwtDecoder jwtDecoder(
            @Value("${security.jwt.issuer-uri}") String issuer,
            @Value("${security.jwt.jwk-set-uri}") String jwkSetUri,
            @Value("${security.jwt.audience}") String audience) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(new org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer), audienceValidator(audience)));
        return decoder;
    }

    static OAuth2TokenValidator<Jwt> audienceValidator(String audience) {
        return jwt -> jwt.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Required audience is missing", null));
    }

    @Bean
    JwtAuthenticationConverter keycloakJwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(KeycloakSecurityConfig::realmAuthorities);
        return converter;
    }

    private static Collection<GrantedAuthority> realmAuthorities(Jwt jwt) {
        Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
        Object roles = realmAccess == null ? null : realmAccess.get("roles");
        if (roles instanceof Collection<?> values) {
            values.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role.toUpperCase(Locale.ROOT)))
                    .forEach(authorities::add);
        }
        return authorities;
    }

    @Bean
    SecurityWebFilterChain securityWebFilterChain(
            ServerHttpSecurity http,
            JwtAuthenticationConverter keycloakJwtAuthenticationConverter) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(exchange -> exchange
                        .pathMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .pathMatchers("/actuator/prometheus").permitAll()
                        .pathMatchers("/actuator/**").denyAll()
                        .pathMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html",
                                "/graphiql", "/graphiql/**").permitAll()
                        .pathMatchers(org.springframework.http.HttpMethod.GET, "/ws/**").permitAll()
                        .pathMatchers("/api/**", "/graphql", "/ws/**")
                        .access((authentication, context) -> authentication.map(auth ->
                                new AuthorizationDecision(hasScopedResourceAccess(auth, context))))
                        .anyExchange().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt ->
                        jwt.jwtAuthenticationConverter(
                                new ReactiveJwtAuthenticationConverterAdapter(keycloakJwtAuthenticationConverter))))
                .build();
    }

    private static boolean hasScopedResourceAccess(Authentication authentication, AuthorizationContext context) {
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            return false;
        }

        Set<String> roles = new LinkedHashSet<>();
        authentication.getAuthorities().forEach(authority -> roles.add(authority.getAuthority()));
        String path = context.getExchange().getRequest().getURI().getPath();
        if (path.startsWith("/api/admin/")) {
            return roles.contains("ROLE_ADMIN");
        }
        if (roles.contains("ROLE_ADMIN")) {
            return false;
        }
        Set<String> allowedIds = new LinkedHashSet<>();
        if (roles.contains("ROLE_PATIENT")) {
            addStringClaim(jwtAuthentication.getToken(), allowedIds, "patient_id");
        }
        if (roles.contains("ROLE_CLINICIAN")) {
            addCollectionClaim(jwtAuthentication.getToken(), allowedIds, "patient_ids");
            addCollectionClaim(jwtAuthentication.getToken(), allowedIds, "folder_ids");
        }
        if (allowedIds.isEmpty()) {
            return false;
        }

        String resourceId = pathResourceId(path);
        if (resourceId != null && !allowedIds.contains(resourceId)) {
            return false;
        }

        String patientQueryId = context.getExchange().getRequest().getQueryParams().getFirst("ins");
        return patientQueryId == null || allowedIds.contains(patientQueryId);
    }

    private static String pathResourceId(String path) {
        String prefix;
        if (path.startsWith("/api/patients/")) {
            prefix = "/api/patients/";
        } else if (path.startsWith("/api/telemetrie/vitals/")) {
            prefix = "/api/telemetrie/vitals/";
        } else if (path.startsWith("/api/orchestrateur/prise-en-charge/")
                || path.startsWith("/api/orchestrateur/soap/droits/")
                || path.startsWith("/api/orchestrateur/soap/feuille/")
                || path.startsWith("/api/orchestrateur/soap/historique/")
                || path.startsWith("/api/orchestrateur/soap/garanties/")) {
            prefix = path.substring(0, path.lastIndexOf('/') + 1);
        } else {
            return null;
        }
        String remaining = path.substring(prefix.length());
        int nextSlash = remaining.indexOf('/');
        String resourceId = nextSlash < 0 ? remaining : remaining.substring(0, nextSlash);
        return resourceId.isBlank() ? null : resourceId;
    }

    private static void addStringClaim(Jwt jwt, Set<String> allowed, String claimName) {
        Object value = jwt.getClaims().get(claimName);
        if (value instanceof String stringValue && !stringValue.isBlank()) {
            allowed.add(stringValue);
        }
    }

    private static void addCollectionClaim(Jwt jwt, Set<String> allowed, String claimName) {
        Object value = jwt.getClaims().get(claimName);
        if (value instanceof Collection<?> values) {
            values.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .filter(item -> !item.isBlank())
                    .forEach(allowed::add);
        }
    }
}
