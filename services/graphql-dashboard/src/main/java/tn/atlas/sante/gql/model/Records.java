package tn.atlas.sante.gql.model;

import java.util.List;

public final class Records {
    private Records() {}

    public record ConstantesVitales(
            String horodatage, int frequenceCardiaque, int saturation,
            int tensionSys, int tensionDia, double temperature, int frequenceRespiratoire,
            boolean chuteDetectee) {}

    public record Alerte(String id, String type, String gravite, String message, String horodatage,
                         int news2Score, boolean news2Complete, List<String> news2Details) {}

    public record Traitement(String medicament, String posologie, String depuis) {}

    public record DossierMedical(
            String ins, String nom, String prenom, int age, String serviceHospitalier,
            String pathologie, String risque, String profil,
            ConstantesVitales constantes, List<Alerte> alertes,
            List<Traitement> traitements, List<String> historiqueSoins) {}

    public record FicheIntervention(
            String ins, DossierMedical patient, String synthese, String priorite,
            ConstantesVitales constantes, List<Alerte> alertesRecentes) {}
}
