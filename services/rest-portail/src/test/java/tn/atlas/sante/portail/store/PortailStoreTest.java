package tn.atlas.sante.portail.store;

import tn.atlas.sante.portail.model.Models.Creneau;
import tn.atlas.sante.portail.model.Models.PatientUpdate;
import tn.atlas.sante.portail.model.Models.RendezVous;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@EnabledIfEnvironmentVariable(
        named = "PORTAL_TEST_DB_URL",
        matches = "jdbc:postgresql://.+_test(_[a-z0-9]+)?$")
@Transactional
class PortailStoreTest {

    private static final String INS = "90000001";

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("PORTAL_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv()
                .getOrDefault("PORTAL_TEST_DB_USERNAME", "portal"));
        registry.add("spring.datasource.password", () -> System.getenv()
                .getOrDefault("PORTAL_TEST_DB_PASSWORD", ""));
    }

    @Autowired
    private PortailStore store;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @Test
    void invalidRescheduleKeepsTheExistingSlotReserved() {
        RendezVous created = store.creerRdv(INS, "CR-101", "Consultation");

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> store.modifierRdv(created.id(), "CR-999", "Nouveau motif"));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("CR-101", store.rdvs(INS).get(0).creneauId());
        assertFalse(slot(store, "CR-101").disponible());
    }

    @Test
    void appointmentsAreReturnedNewestFirst() {
        RendezVous first = store.creerRdv(INS, "CR-101", "Premier rendez-vous");
        RendezVous second = store.creerRdv(INS, "CR-102", "Deuxième rendez-vous");

        assertEquals(second.id(), store.rdvs(INS).get(0).id());
        assertEquals(first.id(), store.rdvs(INS).get(1).id());
    }

    @Test
    void validRescheduleReleasesTheOldSlotAndReservesTheNewOne() {
        RendezVous created = store.creerRdv(INS, "CR-101", "Consultation");

        RendezVous updated = store.modifierRdv(created.id(), "CR-102", "Suivi");

        assertEquals("CR-102", updated.creneauId());
        assertTrue(slot(store, "CR-101").disponible());
        assertFalse(slot(store, "CR-102").disponible());
    }

    @Test
    void reschedulingToTheSameSlotDoesNotReleaseIt() {
        RendezVous created = store.creerRdv(INS, "CR-101", "Consultation");

        RendezVous updated = store.modifierRdv(created.id(), "CR-101", "Motif mis à jour");

        assertEquals("Motif mis à jour", updated.motif());
        assertFalse(slot(store, "CR-101").disponible());
    }

    @Test
    void availableSlotsAreAlwaysInTheFuture() {
        assertTrue(store.creneaux(null).stream()
                .filter(Creneau::disponible)
                .allMatch(creneau -> LocalDateTime.parse(creneau.debut()).isAfter(LocalDateTime.now())));
    }

    @Test
    void retriesWithTheSameIdempotencyKeyReuseMissionAndEmergencyAppointmentAfterStoreRecreation() {
        var first = store.declencherAmbulance(INS, "CRITIQUE", "Alerte domicile", "alert-AL-123");

        PortailStore restartedStore = new PortailStore(jdbc);
        var retry = restartedStore.declencherAmbulance(
                INS, "CRITIQUE", "Alerte domicile", "alert-AL-123");

        assertEquals(first, retry);
        assertEquals(1, restartedStore.ambulances().size());
        assertEquals(1, restartedStore.rdvs(INS).size());
    }

    @Test
    void reusingAnIdempotencyKeyForDifferentRequestReturnsConflict() {
        store.declencherAmbulance(INS, "CRITIQUE", "Alerte domicile", "alert-AL-123");

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> store.declencherAmbulance(INS, "ELEVE", "Autre motif", "alert-AL-123"));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(1, store.ambulances().size());
        assertEquals(1, store.rdvs(INS).size());
    }

    @Test
    void ambulanceCompensationCancelsMissionAndReleasesEmergencyAppointmentIdempotently() {
        var mission = store.declencherAmbulance(
                INS, "CRITIQUE", "Alerte domicile", "alert-compensate-1");
        String appointmentSlot = store.rdvs(INS).get(0).creneauId();

        var cancelled = store.annulerAmbulance(mission.id());
        var repeatedCancellation = store.annulerAmbulance(mission.id());

        assertEquals("ANNULEE", cancelled.statut());
        assertEquals(cancelled, repeatedCancellation);
        assertTrue(store.rdvs(INS).isEmpty());
        assertTrue(slot(store, appointmentSlot).disponible());
    }

    @Test
    void emergencyDispatchesAllocateAdditionalSlotWhenSeededEmergencySlotsAreFull() {
        store.declencherAmbulance(INS, "CRITIQUE", "Alerte 1", "alert-1");
        store.declencherAmbulance(INS, "CRITIQUE", "Alerte 2", "alert-2");
        store.declencherAmbulance(INS, "CRITIQUE", "Alerte 3", "alert-3");

        assertEquals(3, store.ambulances().size());
        assertEquals(3, store.rdvs(INS).size());
    }

    @Test
    void patientUpdatesAndAppointmentsAreVisibleFromANewStoreInstance() {
        store.updatePatient(INS, new PatientUpdate("555-0101", null, null, null));
        RendezVous created = store.creerRdv(INS, "CR-101", "Consultation cardiologique");

        PortailStore restartedStore = new PortailStore(jdbc);

        assertEquals("555-0101", restartedStore.getPatient(INS).telephone());
        assertEquals(created, restartedStore.getRdv(created.id()));
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void versionedAndRepeatableMigrationsRemainSafeToRunAgain() {
        Integer patientsBefore = jdbc.queryForObject("SELECT count(*) FROM portal_patients", Integer.class);
        Integer slotsBefore = jdbc.queryForObject("SELECT count(*) FROM appointment_slots", Integer.class);
        Integer prescriptionsBefore = jdbc.queryForObject("SELECT count(*) FROM prescriptions", Integer.class);

        flyway.migrate();

        assertEquals(patientsBefore,
                jdbc.queryForObject("SELECT count(*) FROM portal_patients", Integer.class));
        assertEquals(slotsBefore,
                jdbc.queryForObject("SELECT count(*) FROM appointment_slots", Integer.class));
        assertEquals(prescriptionsBefore,
                jdbc.queryForObject("SELECT count(*) FROM prescriptions", Integer.class));
    }

    private Creneau slot(PortailStore store, String id) {
        return store.creneaux(null).stream()
                .filter(creneau -> creneau.id().equals(id))
                .findFirst()
                .orElseThrow();
    }
}
