package tn.atlas.sante.soap.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class PatientAccessPolicyTest {

    private final PatientAccessPolicy policy = new PatientAccessPolicy();

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void permitsOnlyThePatientScopedByTheJwt() {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
                .claim("patient_id", "90000001").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
                jwt, List.of(new SimpleGrantedAuthority("ROLE_PATIENT"))));

        assertDoesNotThrow(() -> policy.requireAccess("90000001"));
        assertThrows(AccessDeniedException.class, () -> policy.requireAccess("90000002"));
    }
}
