package tn.atlas.sante.gql.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class PatientAccessPolicyTest {

    private final PatientAccessPolicy policy = new PatientAccessPolicy();

    @Test
    void patientIsLimitedToPatientIdClaim() {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
                .claim("patient_id", "90000001").build();
        JwtAuthenticationToken patient = new JwtAuthenticationToken(
                jwt, List.of(new SimpleGrantedAuthority("ROLE_PATIENT")));

        assertTrue(policy.canAccess(patient, "90000001"));
        assertFalse(policy.canAccess(patient, "90000002"));
    }

    @Test
    void clinicianMustHaveExplicitPatientOrFolderScope() {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
                .claim("folder_ids", List.of("90000001")).build();
        JwtAuthenticationToken clinician = new JwtAuthenticationToken(
                jwt, List.of(new SimpleGrantedAuthority("ROLE_CLINICIAN")));

        assertTrue(policy.canAccess(clinician, "90000001"));
        assertFalse(policy.canAccess(clinician, "90000002"));
        assertFalse(policy.canAccess(
                new UsernamePasswordAuthenticationToken("anonymous", "n/a"), "90000001"));
    }
}
