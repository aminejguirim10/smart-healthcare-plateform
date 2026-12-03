package tn.atlas.sante.portail.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public final class Models {
    private Models() {}

    public record PatientProfil(
            String ins,
            String nom,
            String prenom,
            String telephone,
            String email,
            String adresse,
            String ville,
            String serviceHospitalier
    ) {}

    public record PatientUpdate(
            String telephone,
            String email,
            String adresse,
            String ville
    ) {}

    public record Creneau(
            String id,
            String specialite,
            String praticien,
            String debut,
            boolean disponible
    ) {}

    public record RendezVous(
            String id,
            String ins,
            String creneauId,
            String specialite,
            String praticien,
            String debut,
            String motif,
            String statut
    ) {}

    public record RendezVousRequest(
            @NotBlank String ins,
            @NotBlank String creneauId,
            @NotBlank String motif
    ) {}

    public record Ordonnance(
            String id,
            String ins,
            String date,
            String praticien,
            List<String> medicaments,
            String renouvelable
    ) {}

    public record AmbulanceMission(
            String id,
            String ins,
            String priorite,
            String destination,
            String statut,
            String etaMinutes,
            String horodatage
    ) {}

    public record AmbulanceRequest(
            @NotBlank String ins,
            @NotNull String priorite,
            String motif
    ) {}
}
