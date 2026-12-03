package tn.atlas.sante.portail.security;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import tn.atlas.sante.portail.api.PortailController;
import tn.atlas.sante.portail.config.KeycloakSecurityConfig;
import tn.atlas.sante.portail.model.Models.PatientProfil;
import tn.atlas.sante.portail.store.PortailStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PortailController.class)
@AutoConfigureMockMvc
@Import({KeycloakSecurityConfig.class, PatientAccessPolicy.class})
class PatientAuthorizationMvcTest {

    private static final String PATIENT_ID = "90000001";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private JwtDecoder jwtDecoder;

    @MockBean
    private PortailStore store;

    @Test
    void deniesUnauthenticatedPatientRead() throws Exception {
        mockMvc.perform(get("/api/patients/{ins}", PATIENT_ID))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void allowsPatientToReadOnlyOwnRecord() throws Exception {
        when(store.getPatient(PATIENT_ID))
                .thenReturn(new PatientProfil(PATIENT_ID, "Demo", "Patient", null, null, null, null, "Demo"));

        mockMvc.perform(get("/api/patients/{ins}", PATIENT_ID)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_PATIENT"))
                                .jwt(token -> token.claim("patient_id", PATIENT_ID))))
                .andExpect(status().isOk());
    }

    @Test
    void forbidsPatientFromReadingAnotherRecord() throws Exception {
        mockMvc.perform(get("/api/patients/{ins}", "90000002")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_PATIENT"))
                                .jwt(token -> token.claim("patient_id", PATIENT_ID))))
                .andExpect(status().isForbidden());
    }

    @Test
    void allowsClinicianOnlyForExplicitlyScopedFolderIds() throws Exception {
        when(store.getPatient(PATIENT_ID))
                .thenReturn(new PatientProfil(PATIENT_ID, "Demo", "Patient", null, null, null, null, "Demo"));

        mockMvc.perform(get("/api/patients/{ins}", PATIENT_ID)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CLINICIAN"))
                                .jwt(token -> token.claim("folder_ids", List.of(PATIENT_ID)))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/patients/{ins}", "90000002")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CLINICIAN"))
                                .jwt(token -> token.claim("folder_ids", List.of(PATIENT_ID)))))
                .andExpect(status().isForbidden());
    }
}
