package tn.atlas.sante.orch.workflow;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tn.atlas.sante.orch.security.KeycloakBearerTokenProvider;
import tn.atlas.sante.orch.soap.SoapModels;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PriseEnChargeServiceTest {

    private HttpServer server;
    private ExecutorService serverExecutor;
    private SoapModels.DossierPatientPort soap;
    private AtomicInteger ambulanceCalls;
    private AtomicInteger ambulanceCompensations;
    private AtomicInteger graphqlWrites;
    private AtomicInteger graphqlCompensations;
    private AtomicInteger graphqlReads;
    private volatile boolean graphqlWriteFailure;
    private volatile int transientAmbulanceFailures;
    private volatile int unavailableAmbulanceResponses;
    private volatile long firstAmbulanceDelayMillis;
    private PriseEnChargeService workflow;

    @BeforeEach
    void setUp() throws IOException {
        ambulanceCalls = new AtomicInteger();
        ambulanceCompensations = new AtomicInteger();
        graphqlWrites = new AtomicInteger();
        graphqlCompensations = new AtomicInteger();
        graphqlReads = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverExecutor = Executors.newFixedThreadPool(4);
        server.setExecutor(serverExecutor);
        server.createContext("/", this::handle);
        server.start();

        soap = mock(SoapModels.DossierPatientPort.class);
        SoapModels.DroitsCnam rights = new SoapModels.DroitsCnam();
        rights.setDroitsOuverts(true);
        when(soap.verifierDroitsCNAM("PAT-1", "CS-URGENCE")).thenReturn(rights);
        SoapModels.FeuilleDeSoins feuille = new SoapModels.FeuilleDeSoins();
        feuille.setStatut("CERTIFIEE");
        feuille.setNumeroFeuille("FS-TEST");
        when(soap.emettreFeuilleDeSoins(org.mockito.ArgumentMatchers.eq("PAT-1"),
                org.mockito.ArgumentMatchers.any())).thenReturn(feuille);
        workflow = workflow(Duration.ofSeconds(1));
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        serverExecutor.shutdownNow();
    }

    @Test
    void repeatedRequestReturnsPersistedResultWithoutRepeatingEffects() {
        Map<String, Object> first = workflow.executer("PAT-1", alert());
        Map<String, Object> second = workflow.executer("PAT-1", alert());

        assertThat(first.get("executionStatus")).isEqualTo("TERMINE");
        assertThat(second.get("executionStatus")).isEqualTo("TERMINE");
        assertThat(ambulanceCalls).hasValue(1);
        assertThat(graphqlWrites).hasValue(1);
        assertThat(graphqlReads).hasValue(1);
    }

    @Test
    void retriesAnIdempotentAmbulanceRequestAfterOneTransientFailure() {
        transientAmbulanceFailures = 1;

        Map<String, Object> result = workflow.executer("PAT-1", alert());

        assertThat(result.get("executionStatus")).isEqualTo("TERMINE");
        assertThat(ambulanceCalls).hasValue(2);
        assertThat(graphqlWrites).hasValue(1);
    }

    @Test
    void compensatesKnownSideEffectsWhenGraphqlIngestionFails() {
        graphqlWriteFailure = true;

        Map<String, Object> result = workflow.executer("PAT-1", alert());

        assertThat(result.get("executionStatus")).isEqualTo("DEGRADE");
        assertThat(result.get("compensationStatus")).isEqualTo("COMPENSEE");
        assertThat(stepStatus(result, 6)).isEqualTo("COMPENSEE");
        assertThat(ambulanceCompensations).hasValue(1);
        assertThat(graphqlCompensations).hasValue(1);
        verify(soap).annulerFeuilleDeSoins("PAT-1", "FS-TEST");
    }

    @Test
    void rejectedSoapBusinessOutcomeIsNotReportedAsCompleted() {
        SoapModels.DroitsCnam refusedRights = new SoapModels.DroitsCnam();
        refusedRights.setDroitsOuverts(false);
        when(soap.verifierDroitsCNAM("PAT-1", "CS-URGENCE")).thenReturn(refusedRights);
        SoapModels.FeuilleDeSoins rejectedFeuille = new SoapModels.FeuilleDeSoins();
        rejectedFeuille.setStatut("REJETEE");
        when(soap.emettreFeuilleDeSoins(org.mockito.ArgumentMatchers.eq("PAT-1"),
                org.mockito.ArgumentMatchers.any())).thenReturn(rejectedFeuille);

        Map<String, Object> result = workflow.executer("PAT-1", alert());

        assertThat(result.get("executionStatus")).isEqualTo("DEGRADE");
        assertThat(stepStatus(result, 2)).isEqualTo("REFUS");
        assertThat(stepStatus(result, 3)).isEqualTo("REJETEE");
    }

    @Test
    void timeoutAndOutageArePersistedAsUnknownWithoutRepeatingOnDuplicate() {
        firstAmbulanceDelayMillis = 350;
        workflow = workflow(Duration.ofMillis(100));

        Map<String, Object> first = workflow.executer("PAT-1", alert());
        Map<String, Object> duplicate = workflow.executer("PAT-1", alert());

        assertThat(first.get("executionStatus")).isEqualTo("DEGRADE");
        assertThat(stepStatus(first, 4)).isEqualTo("INCONNU");
        assertThat(duplicate.get("executionStatus")).isEqualTo("DEGRADE");
        assertThat(ambulanceCalls).hasValue(2);
        assertThat(graphqlWrites).hasValue(0);
    }

    private PriseEnChargeService workflow(Duration timeout) {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:service_" + UUID.randomUUID().toString().replace("-", "")
                + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
        WorkflowExecutionStore store = new WorkflowExecutionStore(new JdbcTemplate(dataSource), new ObjectMapper());
        int port = server.getAddress().getPort();
        String baseUrl = "http://127.0.0.1:" + port;
        return new PriseEnChargeService(
                soap,
                new KeycloakBearerTokenProvider("", "", "", "test-service-token"),
                store,
                new WorkflowCircuitBreakers(),
                new ObjectMapper(),
                new SimpleMeterRegistry(),
                baseUrl,
                baseUrl + "/graphql",
                baseUrl,
                timeout,
                timeout);
    }

    private Map<String, Object> alert() {
        Map<String, Object> vitals = Map.of("heartRate", 130, "spo2", 88);
        return Map.of(
                "id", "AL-TEST-1",
                "type", "CRITIQUE",
                "severity", "CRITIQUE",
                "message", "Synthetic test alert",
                "timestampMs", 1_700_000_000_000L,
                "vitals", vitals);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if ("/api/urgences/ambulance".equals(path)) {
            int call = ambulanceCalls.incrementAndGet();
            if (firstAmbulanceDelayMillis > 0) {
                try {
                    Thread.sleep(firstAmbulanceDelayMillis);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            if (call <= transientAmbulanceFailures || unavailableAmbulanceResponses > 0) {
                if (unavailableAmbulanceResponses > 0) {
                    unavailableAmbulanceResponses--;
                }
                respond(exchange, 503, "{\"error\":\"temporary\"}");
            } else {
                respond(exchange, 200, "{\"missionId\":\"AMB-TEST\"}");
            }
        } else if ("/api/urgences/ambulance/AMB-TEST/annuler".equals(path)) {
            ambulanceCompensations.incrementAndGet();
            respond(exchange, 200, "{\"statut\":\"ANNULEE\"}");
        } else if (path.matches("/internal/alertes/[^/]+/compensate")) {
            graphqlCompensations.incrementAndGet();
            respond(exchange, 200, "{\"compensated\":true}");
        } else if ("/internal/alertes".equals(path)) {
            graphqlWrites.incrementAndGet();
            respond(exchange, graphqlWriteFailure ? 503 : 200, "{}");
        } else if ("/graphql".equals(path)) {
            graphqlReads.incrementAndGet();
            respond(exchange, 200, "{\"data\":{\"ficheIntervention\":{\"ins\":\"PAT-1\"}}}");
        } else {
            respond(exchange, 404, "{}");
        }
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        try {
            exchange.sendResponseHeaders(status, response.length);
            exchange.getResponseBody().write(response);
        } catch (IOException ignored) {
            // The test intentionally lets the client time out on the first ambulance attempt.
        } finally {
            exchange.close();
        }
    }

    @SuppressWarnings("unchecked")
    private String stepStatus(Map<String, Object> result, int order) {
        return ((java.util.List<Map<String, Object>>) result.get("etapes")).stream()
                .filter(step -> ((Number) step.get("ordre")).intValue() == order)
                .findFirst()
                .orElseThrow()
                .get("statut")
                .toString();
    }
}
