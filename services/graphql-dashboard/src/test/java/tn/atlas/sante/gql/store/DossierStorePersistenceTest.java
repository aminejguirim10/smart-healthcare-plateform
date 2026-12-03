package tn.atlas.sante.gql.store;

import com.fasterxml.jackson.databind.ObjectMapper;
import tn.atlas.sante.gql.model.Records.Alerte;
import tn.atlas.sante.gql.model.Records.ConstantesVitales;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DossierStorePersistenceTest {

    private EmbeddedDatabase database;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        database = new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .setName("dashboard-" + UUID.randomUUID())
                .addScript("db/migration/V1__dashboard_dossiers.sql")
                .addScript("db/migration/V2__dashboard_alert_reversions.sql")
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
    void alertUpdatesSurviveStoreRecreation() {
        DossierStore first = newStore();
        first.enrichirAlerte(
                "90000001",
                new Alerte("AL-PERSIST", "TEST", "CRITIQUE", "Alerte synthétique", "2026-12-02T00:00:00Z",
                        8, true, List.of("SpO2 basse")),
                new ConstantesVitales("2026-12-02T00:00:00Z", 140, 86, 180, 110, 37.5, 28, false));

        DossierStore restarted = newStore();

        assertEquals("AL-PERSIST", restarted.patient("90000001").alertes().get(0).id());
        assertEquals(86, restarted.patient("90000001").constantes().saturation());
    }

    @Test
    void compensationRestoresDashboardSnapshotAndCannotBeReapplied() {
        DossierStore store = newStore();
        var original = store.patient("90000001");
        Alerte alert = new Alerte("AL-ROLLBACK", "TEST", "CRITIQUE", "Alerte synthétique",
                "2026-12-02T00:00:00Z", 8, true, List.of("SpO2 basse"));
        ConstantesVitales vitals = new ConstantesVitales(
                "2026-12-02T00:00:00Z", 140, 86, 180, 110, 37.5, 28, false);

        store.enrichirAlerte("90000001", alert, vitals);
        assertEquals("AL-ROLLBACK", store.patient("90000001").alertes().get(0).id());
        assertEquals(true, store.compenserAlerte("90000001", "AL-ROLLBACK"));
        assertEquals(true, store.compenserAlerte("90000001", "AL-ROLLBACK"));
        store.enrichirAlerte("90000001", alert, vitals);

        DossierStore restarted = newStore();
        assertEquals(original, restarted.patient("90000001"));
    }

    private DossierStore newStore() {
        return new DossierStore(jdbc, new ObjectMapper());
    }
}
