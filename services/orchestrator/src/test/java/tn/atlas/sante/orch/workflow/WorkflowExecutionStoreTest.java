package tn.atlas.sante.orch.workflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowExecutionStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void restartMarksInflightStepUnknownAndDuplicateLoadsDurableResult() {
        String databaseName = "workflow_" + UUID.randomUUID().toString().replace("-", "");
        JdbcTemplate firstConnection = jdbc(databaseName);
        ObjectMapper mapper = new ObjectMapper();
        WorkflowExecutionStore firstStore = new WorkflowExecutionStore(firstConnection, mapper);

        Map<String, Object> initial = initialResult();
        WorkflowExecutionStore.StartResult started =
                firstStore.startOrLoad("alert-key", "PAT-1", "payload-hash", initial);
        assertThat(started.created()).isTrue();

        Map<String, Object> inFlight = started.result();
        setStepStatus(inFlight, 4, "EN_COURS");
        firstStore.save("alert-key", inFlight, 4);

        // A new datasource/store instance models the service process coming back against the same file DB.
        WorkflowExecutionStore restartedStore =
                new WorkflowExecutionStore(jdbc(databaseName), mapper);
        restartedStore.recoverInterruptedExecutions();

        Map<String, Object> recovered = restartedStore.find("alert-key").orElseThrow();
        assertThat(recovered.get("executionStatus")).isEqualTo("DEGRADE");
        assertThat(stepStatus(recovered, 4)).isEqualTo("INCONNU");
        assertThat(stepStatus(recovered, 5)).isEqualTo("NON_EXECUTE");

        WorkflowExecutionStore.StartResult duplicate =
                restartedStore.startOrLoad("alert-key", "PAT-1", "payload-hash", initialResult());
        assertThat(duplicate.created()).isFalse();
        assertThat(duplicate.result().get("executionStatus")).isEqualTo("DEGRADE");
        assertThat(stepStatus(duplicate.result(), 4)).isEqualTo("INCONNU");
    }

    @Test
    void rejectsReuseOfAnAlertKeyForDifferentPatientOrPayload() {
        WorkflowExecutionStore store = new WorkflowExecutionStore(jdbc("workflow_" + UUID.randomUUID()), new ObjectMapper());
        store.startOrLoad("alert-key", "PAT-1", "payload-hash", initialResult());

        assertThatThrownBy(() ->
                store.startOrLoad("alert-key", "PAT-2", "payload-hash", initialResult()))
                .isInstanceOf(WorkflowExecutionStore.IdempotencyConflictException.class);
        assertThatThrownBy(() ->
                store.startOrLoad("alert-key", "PAT-1", "different-payload", initialResult()))
                .isInstanceOf(WorkflowExecutionStore.IdempotencyConflictException.class);
    }

    private JdbcTemplate jdbc(String name) {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:file:" + tempDir.resolve(name) + ";DB_CLOSE_ON_EXIT=FALSE");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        new ResourceDatabasePopulator(new org.springframework.core.io.ClassPathResource("schema.sql"))
                .execute(dataSource);
        return new JdbcTemplate(dataSource);
    }

    private Map<String, Object> initialResult() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("executionStatus", "EN_COURS");
        result.put("etapes", new ArrayList<>(List.of(
                step(1, "OK"),
                step(2, "PENDING"),
                step(3, "PENDING"),
                step(4, "PENDING"),
                step(5, "PENDING"))));
        return result;
    }

    private Map<String, Object> step(int order, String status) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("ordre", order);
        step.put("statut", status);
        step.put("detail", null);
        return step;
    }

    private void setStepStatus(Map<String, Object> result, int order, String status) {
        steps(result).stream()
                .filter(step -> ((Number) step.get("ordre")).intValue() == order)
                .findFirst()
                .orElseThrow()
                .put("statut", status);
    }

    private String stepStatus(Map<String, Object> result, int order) {
        return steps(result).stream()
                .filter(step -> ((Number) step.get("ordre")).intValue() == order)
                .findFirst()
                .orElseThrow()
                .get("statut").toString();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> steps(Map<String, Object> result) {
        return (List<Map<String, Object>>) result.get("etapes");
    }
}
