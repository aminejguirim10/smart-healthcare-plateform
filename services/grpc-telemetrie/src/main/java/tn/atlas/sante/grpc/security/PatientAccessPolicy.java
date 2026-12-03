package tn.atlas.sante.grpc.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

@Component
public class PatientAccessPolicy {

    public boolean canAccess(String patientId) {
        return patientId != null
                && accessiblePatientIds(SecurityContextHolder.getContext().getAuthentication()).contains(patientId);
    }

    public void requireAccess(String patientId) {
        if (!canAccess(patientId)) {
            throw new AccessDeniedException("The token is not scoped to this patient or folder");
        }
    }

    private Set<String> accessiblePatientIds(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            return Set.of();
        }
        Set<String> authorities = new LinkedHashSet<>();
        authentication.getAuthorities().forEach(authority -> authorities.add(authority.getAuthority()));
        Set<String> allowed = new LinkedHashSet<>();
        if (authorities.contains("ROLE_PATIENT")) {
            Object value = jwtAuthentication.getToken().getClaims().get("patient_id");
            if (value instanceof String id && !id.isBlank()) {
                allowed.add(id);
            }
        }
        if (authorities.contains("ROLE_CLINICIAN")) {
            addCollectionClaim(jwtAuthentication, allowed, "patient_ids");
            addCollectionClaim(jwtAuthentication, allowed, "folder_ids");
        }
        return Set.copyOf(allowed);
    }

    private void addCollectionClaim(JwtAuthenticationToken authentication, Set<String> allowed, String claim) {
        Object value = authentication.getToken().getClaims().get(claim);
        if (value instanceof Collection<?> values) {
            values.stream().filter(String.class::isInstance).map(String.class::cast)
                    .filter(item -> !item.isBlank()).forEach(allowed::add);
        }
    }
}
