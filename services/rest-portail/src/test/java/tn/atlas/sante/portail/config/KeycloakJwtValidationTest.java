package tn.atlas.sante.portail.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.jwk.source.JWKSource;

class KeycloakJwtValidationTest {

    private static final String ISSUER = "https://identity.demo.invalid/realms/chu-atlas-demo";
    private static final String AUDIENCE = "chu-atlas-api";

    private JwtEncoder encoder;
    private JwtDecoder decoder;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        RSAKey signingKey = new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
                .privateKey((java.security.interfaces.RSAPrivateKey) keyPair.getPrivate())
                .keyID("ephemeral-test-key")
                .build();
        JWKSource<SecurityContext> jwkSource = new ImmutableJWKSet<>(new JWKSet(signingKey));
        encoder = new NimbusJwtEncoder(jwkSource);
        NimbusJwtDecoder nimbusDecoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) keyPair.getPublic()).build();
        nimbusDecoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER), KeycloakSecurityConfig.audienceValidator(AUDIENCE)));
        decoder = nimbusDecoder;
    }

    @Test
    void acceptsSignedTokenWithExpectedIssuerAudienceAndLifetime() {
        assertDoesNotThrow(() -> decoder.decode(token(ISSUER, AUDIENCE, Instant.now().plusSeconds(120))));
    }

    @Test
    void rejectsWrongIssuer() {
        assertThrows(JwtException.class,
                () -> decoder.decode(token("https://identity.demo.invalid/realms/other", AUDIENCE,
                        Instant.now().plusSeconds(120))));
    }

    @Test
    void rejectsWrongAudience() {
        assertThrows(JwtException.class,
                () -> decoder.decode(token(ISSUER, "other-api", Instant.now().plusSeconds(120))));
    }

    @Test
    void rejectsExpiredToken() {
        assertThrows(JwtException.class,
                () -> decoder.decode(token(ISSUER, AUDIENCE, Instant.now().minusSeconds(600))));
    }

    @Test
    void rejectsTamperedSignature() {
        String[] parts = token(ISSUER, AUDIENCE, Instant.now().plusSeconds(120)).split("\\.");
        parts[2] = (parts[2].charAt(0) == 'A' ? 'B' : 'A') + parts[2].substring(1);
        assertThrows(JwtException.class, () -> decoder.decode(String.join(".", parts)));
    }

    private String token(String issuer, String audience, Instant expiresAt) {
        Instant now = Instant.now();
        Instant issuedAt = expiresAt.isBefore(now) ? expiresAt.minusSeconds(120) : now;
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("demo-user")
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .audience(List.of(audience))
                .build();
        return encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).keyId("ephemeral-test-key").build(), claims))
                .getTokenValue();
    }
}
