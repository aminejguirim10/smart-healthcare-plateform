package tn.atlas.sante.gql.store;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import tn.atlas.sante.gql.model.Records.Alerte;
import tn.atlas.sante.gql.model.Records.ConstantesVitales;
import tn.atlas.sante.gql.model.Records.DossierMedical;
import tn.atlas.sante.gql.model.Records.FicheIntervention;
import tn.atlas.sante.gql.model.Records.Traitement;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class DossierStore {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final Map<String, DossierMedical> dossiers = new ConcurrentHashMap<>();

    public DossierStore(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        seed(new DossierMedical(
                "90000001", "Ben Salem", "Amina", 61, "Cardiologie", "Insuffisance cardiaque", "CRITIQUE",
                "Suivi à domicile, holter + oxymètre. ALD 100%.",
                new ConstantesVitales(now(), 118, 89, 162, 98, 37.4, 24, false),
                List.of(new Alerte("AL-901", "TACHYCARDIE", "CRITIQUE", "FC 118 bpm au-dessus du seuil 110", now(), 0, false, List.of())),
                List.of(
                        new Traitement("Bisoprolol", "2.5 mg matin", "2024-03-11"),
                        new Traitement("Aspirine", "75 mg", "2023-09-02")),
                List.of("CS cardiologie 12/10/2026", "ECG d'effort 02/07/2026", "Hospitalisation courte 18/01/2026")));
        seed(new DossierMedical(
                "90000002", "Trabelsi", "Youssef", 54, "Pneumologie", "BPCO", "ELEVE",
                "Oxygénothérapie nocturne. Ex-fumeur.",
                new ConstantesVitales(now(), 88, 91, 138, 86, 36.8, 22, false),
                List.of(new Alerte("AL-440", "DESATURATION", "ELEVE", "SpO2 91%", "2026-11-20T22:11:00Z", 0, false, List.of())),
                List.of(new Traitement("Salbutamol", "2 bouffées si dyspnée", "2025-01-20")),
                List.of("Consultation pneumo 18/09/2026", "EFR 04/05/2026")));
        seed(new DossierMedical(
                "90000003", "Gharbi", "Leila", 47, "Diabétologie", "Diabète type 2", "MODERE",
                "HbA1c 7.4%. Capteur glycémique continu.",
                new ConstantesVitales(now(), 76, 98, 128, 78, 36.6, 16, false),
                List.of(),
                List.of(new Traitement("Metformine", "1000 mg x2", "2022-06-01")),
                List.of("Bilan diabéto 01/11/2026")));
        seed(new DossierMedical(
                "90000004", "Mansouri", "Karim", 39, "Chirurgie", "Post-op genou", "FAIBLE",
                "Rééducation ambulatoire, pas de télémétrie critique.",
                new ConstantesVitales(now(), 68, 99, 118, 74, 36.5, 14, false),
                List.of(),
                List.of(new Traitement("Paracétamol", "1 g si douleur", "2026-10-28")),
                List.of("Contrôle chir 28/10/2026")));
        seed(new DossierMedical(
                "90000005", "Ben Amor", "Nadia", 58, "Urgences", "HTA mal contrôlée", "ELEVE",
                "Passages fréquents aux urgences, MAPA en cours.",
                new ConstantesVitales(now(), 92, 96, 172, 101, 36.9, 18, false),
                List.of(new Alerte("AL-112", "HYPERTENSION", "ELEVE", "PAS 172 mmHg", "2026-11-19T08:40:00Z", 0, false, List.of())),
                List.of(new Traitement("Amlodipine", "10 mg soir", "2025-11-03")),
                List.of("Passage urgences 19/11/2026")));
        jdbc.query("SELECT ins, dossier_json FROM dashboard_dossiers",
                (rs, row) -> {
                    DossierMedical dossier = read(rs.getString("dossier_json"), DossierMedical.class);
                    dossiers.put(rs.getString("ins"), dossier);
                    return null;
                });
    }

    private void seed(DossierMedical dossier) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM dashboard_dossiers WHERE ins = ?",
                Integer.class, dossier.ins()) == 0) {
            jdbc.update("INSERT INTO dashboard_dossiers (ins, dossier_json) VALUES (?, ?)",
                    dossier.ins(), write(dossier));
        }
    }

    public DossierMedical patient(String ins) {
        return dossiers.get(ins);
    }

    public List<DossierMedical> patients(String service, String pathologie, String risque) {
        return dossiers.values().stream()
                .filter(d -> service == null || service.isBlank() || d.serviceHospitalier().equalsIgnoreCase(service))
                .filter(d -> pathologie == null || pathologie.isBlank()
                        || d.pathologie().toLowerCase().contains(pathologie.toLowerCase()))
                .filter(d -> risque == null || risque.isBlank() || d.risque().equalsIgnoreCase(risque))
                .toList();
    }

    public FicheIntervention fiche(String ins) {
        DossierMedical d = dossiers.get(ins);
        if (d == null) {
            return null;
        }
        String synthese = d.prenom() + " " + d.nom() + ", " + d.age() + " ans, " + d.pathologie()
                + ". Risque " + d.risque() + ". " + d.alertes().size() + " alerte(s) récente(s). "
                + d.profil();
        return new FicheIntervention(ins, d, synthese, d.risque(), d.constantes(), d.alertes());
    }

    @Transactional
    public synchronized void enrichirAlerte(String ins, Alerte alerte, ConstantesVitales constantes) {
        List<String> storedDossiers = jdbc.queryForList(
                "SELECT dossier_json FROM dashboard_dossiers WHERE ins = ? FOR UPDATE",
                String.class, ins);
        if (storedDossiers.isEmpty()) {
            return;
        }
        DossierMedical d = read(storedDossiers.get(0), DossierMedical.class);
        dossiers.put(ins, d);
        if (d.alertes().stream().anyMatch(existing -> existing.id().equals(alerte.id()))) {
            return;
        }
        Integer alreadyReverted = jdbc.queryForObject("""
                SELECT COUNT(*) FROM dashboard_alert_reversions
                 WHERE ins = ? AND alert_id = ?
                """, Integer.class, ins, alerte.id());
        if (alreadyReverted != null && alreadyReverted > 0) {
            return;
        }
        List<Alerte> alertes = new ArrayList<>(d.alertes());
        alertes.add(0, alerte);
        DossierMedical next = new DossierMedical(
                d.ins(), d.nom(), d.prenom(), d.age(), d.serviceHospitalier(), d.pathologie(),
                "CRITIQUE", d.profil(), constantes, alertes, d.traitements(), d.historiqueSoins());
        jdbc.update("""
                INSERT INTO dashboard_alert_reversions (ins, alert_id, prior_dossier_json)
                VALUES (?, ?, ?)
                """, ins, alerte.id(), write(d));
        updateDossier(ins, next);
        dossiers.put(ins, next);
    }

    @Transactional
    public synchronized boolean compenserAlerte(String ins, String alertId) {
        List<AlertReversion> reversions = jdbc.query("""
                SELECT prior_dossier_json, reverted
                  FROM dashboard_alert_reversions
                 WHERE alert_id = ? AND ins = ?
                """, (rs, row) -> new AlertReversion(
                rs.getString("prior_dossier_json"), rs.getBoolean("reverted")), alertId, ins);
        if (reversions.isEmpty()) {
            return false;
        }
        AlertReversion reversion = reversions.get(0);
        if (reversion.reverted()) {
            return true;
        }
        DossierMedical prior = read(reversion.priorDossierJson(), DossierMedical.class);
        updateDossier(ins, prior);
        jdbc.update("""
                UPDATE dashboard_alert_reversions
                   SET reverted = TRUE
                 WHERE alert_id = ? AND ins = ?
                """, alertId, ins);
        dossiers.put(ins, prior);
        return true;
    }

    private void updateDossier(String ins, DossierMedical dossier) {
        int updated = jdbc.update("""
                UPDATE dashboard_dossiers
                   SET dossier_json = ?, updated_at = CURRENT_TIMESTAMP
                 WHERE ins = ?
                """, write(dossier), ins);
        if (updated != 1) {
            throw new IllegalStateException("Dashboard dossier disappeared during alert update");
        }
    }

    private String now() {
        return OffsetDateTime.now().toString();
    }

    private String write(DossierMedical dossier) {
        try {
            return objectMapper.writeValueAsString(dossier);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Dashboard dossier could not be serialized", e);
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Persisted dashboard dossier could not be read", e);
        }
    }

    private record AlertReversion(String priorDossierJson, boolean reverted) {}
}
