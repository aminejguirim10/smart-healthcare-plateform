package tn.atlas.sante.soap.store;

import tn.atlas.sante.soap.model.ActeMedical;
import tn.atlas.sante.soap.model.ComparaisonGaranties;
import tn.atlas.sante.soap.model.DroitsCnam;
import tn.atlas.sante.soap.model.FeuilleDeSoins;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.util.Comparator;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssuranceStoreTest {

    private EmbeddedDatabase database;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        database = new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .setName("assurance-" + UUID.randomUUID())
                .addScript("db/migration/V1__assurance_records.sql")
                .build();
        jdbc = new JdbcTemplate(database);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.shutdown();
        }
    }

    @Test
    void verifiesKnownPatientRightsAndFlagsGhsPriorAuthorization() {
        AssuranceStore store = newStore();

        DroitsCnam cs = store.verifierDroits("90000001", "CS-CARDIO");
        assertTrue(cs.isDroitsOuverts());
        assertEquals(100, cs.getTauxRemboursement());
        assertEquals(450.0, cs.getPlafondAnnuel());

        DroitsCnam ghs = store.verifierDroits("90000002", "GHS-URG");
        assertTrue(ghs.isDroitsOuverts());
        assertEquals(80, ghs.getTauxRemboursement());
        assertTrue(ghs.getMotif().contains("entente préalable"));
    }

    @Test
    void emitsCertifiedAndRejectedCareSheetsAccordingToRights() {
        AssuranceStore store = newStore();
        ActeMedical acte = new ActeMedical("CS", "Consultation", "CS", 1, 50, "2026-11-21", "Dr Salma Ben Youssef");

        FeuilleDeSoins ok = store.emettreFeuille("90000002", acte);
        assertEquals("CERTIFIEE", ok.getStatut());
        assertEquals(40.0, ok.getMontantRembourse());
        assertEquals(10.0, ok.getTicketModerateur());

        FeuilleDeSoins ko = store.emettreFeuille("9999999999999", acte);
        assertEquals("REJETEE", ko.getStatut());
        assertFalse(store.verifierDroits("9999999999999", "CS").isDroitsOuverts());
    }

    @Test
    void comparesCurrentAndPreviousCoveragePeriods() {
        AssuranceStore store = newStore();

        ComparaisonGaranties up = store.comparer("90000001");
        assertEquals(20, up.getEcartTaux());

        ComparaisonGaranties down = store.comparer("90000004");
        assertEquals(-10, down.getEcartTaux());
    }

    @Test
    void emittedCareSheetsSurviveStoreRecreation() {
        AssuranceStore first = newStore();
        ActeMedical acte = new ActeMedical("CS", "Consultation", "CS", 1, 50,
                "2026-11-21", "Dr Salma Ben Youssef");
        first.emettreFeuille("90000002", acte);

        AssuranceStore restarted = newStore();

        assertEquals(1, restarted.historique("90000002").getFeuilles().size());
        assertEquals("CERTIFIEE",
                restarted.historique("90000002").getFeuilles().get(0).getStatut());
    }

    @Test
    void careHistoryIsReturnedNewestFirst() {
        AssuranceStore store = newStore();
        store.emettreFeuille("90000001", new ActeMedical(
                "CS", "Consultation", "CS", 1, 50, "2026-12-03", "Dr Salma Ben Youssef"));

        var feuilles = store.historique("90000001").getFeuilles();

        assertEquals(feuilles.stream()
                .map(FeuilleDeSoins::getHorodatage)
                .sorted(Comparator.reverseOrder())
                .toList(), feuilles.stream().map(FeuilleDeSoins::getHorodatage).toList());
    }

    @Test
    void compensationMarksCareSheetCancelledAndIsIdempotent() {
        AssuranceStore store = newStore();
        FeuilleDeSoins sheet = store.emettreFeuille(
                "90000002",
                new ActeMedical("CS", "Consultation", "CS", 1, 50,
                        "2026-11-21", "Dr Salma Ben Youssef"));

        store.annulerFeuille("90000002", sheet.getNumeroFeuille());
        store.annulerFeuille("90000002", sheet.getNumeroFeuille());

        AssuranceStore restarted = newStore();
        assertEquals("ANNULEE",
                restarted.historique("90000002").getFeuilles().get(0).getStatut());
    }

    private AssuranceStore newStore() {
        return new AssuranceStore(jdbc, new ObjectMapper());
    }
}

