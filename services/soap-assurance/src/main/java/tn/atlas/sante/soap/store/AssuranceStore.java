package tn.atlas.sante.soap.store;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import tn.atlas.sante.soap.model.ActeMedical;
import tn.atlas.sante.soap.model.ComparaisonGaranties;
import tn.atlas.sante.soap.model.DroitsCnam;
import tn.atlas.sante.soap.model.FeuilleDeSoins;
import tn.atlas.sante.soap.model.HistoriqueSoins;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AssuranceStore {

    private static final TypeReference<List<FeuilleDeSoins>> FEUILLES_TYPE = new TypeReference<>() {};
    private static final double PLAFOND_ANNUEL_BASE_TND = 450;

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final Map<String, DroitsCnam> droits = new ConcurrentHashMap<>();
    private final Map<String, DroitsCnam> droitsAnterieurs = new ConcurrentHashMap<>();
    private final Map<String, List<FeuilleDeSoins>> historique = new ConcurrentHashMap<>();

    public AssuranceStore(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        seed("90000001", "CNAM-TN-10001", "VG-TN-10001", "Filière privée — salariée", true, 100, PLAFOND_ANNUEL_BASE_TND);
        seed("90000002", "CNAM-TN-10002", "VG-TN-10002", "Travailleur indépendant", false, 80, PLAFOND_ANNUEL_BASE_TND);
        seed("90000003", "CNAM-TN-10003", "VG-TN-10003", "Filière privée — salariée", true, 100, PLAFOND_ANNUEL_BASE_TND);
        seed("90000004", "CNAM-TN-10004", "VG-TN-10004", "Étudiant à charge", false, 70, PLAFOND_ANNUEL_BASE_TND);
        seed("90000005", "CNAM-TN-10005", "VG-TN-10005", "Filière publique — salariée", false, 80, PLAFOND_ANNUEL_BASE_TND);

        DroitsCnam oldAmina = copy(droits.get("90000001"));
        oldAmina.setTauxRemboursement(80);
        oldAmina.setAld(false);
        oldAmina.setRegime("Filière privée — salariée (droits précédents 2025)");
        droitsAnterieurs.put("90000001", oldAmina);

        DroitsCnam oldYoussef = copy(droits.get("90000002"));
        oldYoussef.setTauxRemboursement(70);
        oldYoussef.setRegime("Travailleur indépendant (droits précédents 2025)");
        droitsAnterieurs.put("90000002", oldYoussef);

        DroitsCnam oldKarim = copy(droits.get("90000004"));
        oldKarim.setTauxRemboursement(80);
        oldKarim.setRegime("Étudiant à charge (droits précédents 2025)");
        droitsAnterieurs.put("90000004", oldKarim);

        historique.computeIfAbsent("90000001", k -> new ArrayList<>()).add(
                feuille("90000001", "VG-TN-10001",
                        new ActeMedical("CS-CARDIO", "Consultation cardiologie", "CS", 1, 70, "2026-10-12", "Dr Salma Ben Youssef"),
                        100));
        initializePersistence();
    }

    private void seed(String ins, String immat, String vignette, String regime, boolean ald, int taux, double plafond) {
        DroitsCnam d = new DroitsCnam();
        d.setIns(ins);
        d.setImmatriculation(immat);
        d.setCodeVignette(vignette);
        d.setRegime(regime);
        d.setAld(ald);
        d.setTauxRemboursement(taux);
        d.setPlafondAnnuel(plafond);
        d.setDroitsOuverts(true);
        d.setMotif(ald ? "Affection de longue durée, prise en charge à 100%" : "Droits ouverts, ticket modérateur selon taux");
        droits.put(ins, d);
        historique.put(ins, new ArrayList<>());
    }

    public DroitsCnam verifierDroits(String ins, String codeActe) {
        DroitsCnam base = droits.get(ins);
        if (base == null) {
            DroitsCnam refus = new DroitsCnam();
            refus.setIns(ins);
            refus.setDroitsOuverts(false);
            refus.setTauxRemboursement(0);
            refus.setMotif("Assuré introuvable au référentiel CNAM simulé");
            return refus;
        }
        DroitsCnam copie = copy(base);
        if (codeActe != null && codeActe.toUpperCase().startsWith("GHS")) {
            copie.setMotif(copie.getMotif() + " | Acte hospitalier GHS soumis à entente préalable");
        }
        return copie;
    }

    @Transactional
    public synchronized FeuilleDeSoins emettreFeuille(String ins, ActeMedical acte) {
        DroitsCnam d = verifierDroits(ins, acte != null ? acte.getCodeActe() : null);
        droits.putIfAbsent(ins, d);
        FeuilleDeSoins f = feuille(ins, d.getCodeVignette(), acte, d.getTauxRemboursement());
        if (!d.isDroitsOuverts()) {
            f.setStatut("REJETEE");
            f.setMontantRembourse(0);
            f.setTicketModerateur(acte != null ? acte.getMontant() : 0);
        }
        historique.computeIfAbsent(ins, k -> new ArrayList<>()).add(f);
        persist(ins);
        return f;
    }

    @Transactional
    public synchronized void annulerFeuille(String ins, String numeroFeuille) {
        List<FeuilleDeSoins> feuilles = historique.get(ins);
        if (feuilles == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Feuille de soins introuvable");
        }
        FeuilleDeSoins feuille = feuilles.stream()
                .filter(item -> item.getNumeroFeuille().equals(numeroFeuille))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Feuille de soins introuvable"));
        if ("ANNULEE".equals(feuille.getStatut())) {
            return;
        }
        feuille.setStatut("ANNULEE");
        persist(ins);
    }

    public HistoriqueSoins historique(String ins) {
        HistoriqueSoins h = new HistoriqueSoins();
        h.setIns(ins);
        List<FeuilleDeSoins> feuilles = new ArrayList<>(historique.getOrDefault(ins, List.of()));
        feuilles.sort(Comparator.comparing(FeuilleDeSoins::getHorodatage,
                Comparator.nullsLast(Comparator.reverseOrder())));
        h.setFeuilles(feuilles);
        return h;
    }

    public ComparaisonGaranties comparer(String ins) {
        ComparaisonGaranties c = new ComparaisonGaranties();
        c.setIns(ins);
        DroitsCnam actuel = verifierDroits(ins, null);
        DroitsCnam ancien = droitsAnterieurs.getOrDefault(ins, actuel);
        c.setDroitsActuels(actuel);
        c.setDroitsAnterieurs(ancien);
        c.setEcartTaux(actuel.getTauxRemboursement() - ancien.getTauxRemboursement());
        if (c.getEcartTaux() > 0) {
            c.setRecommandation("Couverture améliorée (ALD ou revalorisation). Privilégier le parcours de soins coordonné.");
        } else if (c.getEcartTaux() < 0) {
            c.setRecommandation("Taux en baisse. Vérifier le renouvellement des droits et le ticket modérateur.");
        } else {
            c.setRecommandation("Garanties stables d'une période à l'autre.");
        }
        return c;
    }

    private FeuilleDeSoins feuille(String ins, String vignette, ActeMedical acte, int taux) {
        FeuilleDeSoins f = new FeuilleDeSoins();
        f.setNumeroFeuille("FS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        f.setIns(ins);
        f.setCodeVignette(vignette);
        f.setActe(acte);
        double montant = acte != null ? acte.getMontant() : 0;
        f.setMontantEngage(montant);
        f.setMontantRembourse(Math.round(montant * taux) / 100.0);
        f.setTicketModerateur(montant - f.getMontantRembourse());
        f.setStatut("CERTIFIEE");
        f.setHorodatage(OffsetDateTime.now().toString());
        return f;
    }

    private DroitsCnam copy(DroitsCnam s) {
        DroitsCnam d = new DroitsCnam();
        d.setIns(s.getIns());
        d.setImmatriculation(s.getImmatriculation());
        d.setCodeVignette(s.getCodeVignette());
        d.setRegime(s.getRegime());
        d.setAld(s.isAld());
        d.setTauxRemboursement(s.getTauxRemboursement());
        d.setPlafondAnnuel(s.getPlafondAnnuel());
        d.setDroitsOuverts(s.isDroitsOuverts());
        d.setMotif(s.getMotif());
        return d;
    }

    private void initializePersistence() {
        for (String ins : droits.keySet()) {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM assurance_records WHERE ins = ?",
                    Integer.class, ins) == 0) {
                jdbc.update("""
                        INSERT INTO assurance_records
                            (ins, droits_actuels_json, droits_anterieurs_json, historique_json)
                        VALUES (?, ?, ?, ?)
                        """, ins, write(droits.get(ins)), write(droitsAnterieurs.get(ins)),
                        write(historique.getOrDefault(ins, List.of())));
            }
        }

        jdbc.query("""
                SELECT ins, droits_actuels_json, droits_anterieurs_json, historique_json
                  FROM assurance_records
                """, rs -> {
            String ins = rs.getString("ins");
            droits.put(ins, read(rs.getString("droits_actuels_json"), DroitsCnam.class));
            String previous = rs.getString("droits_anterieurs_json");
            if (previous != null && !"null".equals(previous)) {
                droitsAnterieurs.put(ins, read(previous, DroitsCnam.class));
            }
            historique.put(ins, read(rs.getString("historique_json"), FEUILLES_TYPE));
        });
    }

    private void persist(String ins) {
        int updated = jdbc.update("""
                UPDATE assurance_records
                   SET droits_actuels_json = ?, droits_anterieurs_json = ?,
                       historique_json = ?, updated_at = CURRENT_TIMESTAMP
                 WHERE ins = ?
                """, write(droits.get(ins)), write(droitsAnterieurs.get(ins)),
                write(historique.getOrDefault(ins, List.of())), ins);
        if (updated == 0) {
            updated = jdbc.update("""
                    INSERT INTO assurance_records
                        (ins, droits_actuels_json, droits_anterieurs_json, historique_json)
                    VALUES (?, ?, ?, ?)
                    """, ins, write(droits.get(ins)), write(droitsAnterieurs.get(ins)),
                    write(historique.getOrDefault(ins, List.of())));
        }
        if (updated != 1) {
            throw new IllegalStateException("Assurance record could not be persisted");
        }
    }

    private String write(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Assurance record could not be serialized", e);
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Persisted assurance record could not be read", e);
        }
    }

    private <T> T read(String json, TypeReference<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Persisted assurance record could not be read", e);
        }
    }
}
