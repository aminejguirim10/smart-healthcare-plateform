package tn.atlas.sante.orch.workflow;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class WorkflowExecutionStore implements ApplicationRunner {

    private static final TypeReference<LinkedHashMap<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public WorkflowExecutionStore(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public StartResult startOrLoad(
            String idempotencyKey,
            String ins,
            String payloadHash,
            Map<String, Object> initialResult) {
        Optional<StoredExecution> existing = findStored(idempotencyKey);
        if (existing.isPresent()) {
            return existing(existing.get(), ins, payloadHash);
        }

        boolean created = false;
        try {
            created = jdbc.update("""
                    INSERT INTO workflow_executions
                        (idempotency_key, ins, payload_hash, execution_status, current_step, result_json)
                    VALUES (?, ?, ?, 'EN_COURS', 0, ?)
                    """, idempotencyKey, ins, payloadHash, serialize(initialResult)) == 1;
        } catch (DuplicateKeyException ignored) {
            // Another request claimed this alert first. Load and validate its durable record below.
        }

        StoredExecution stored = findStored(idempotencyKey)
                .orElseThrow(() -> new IllegalStateException("Workflow execution was not persisted"));
        StartResult validated = existing(stored, ins, payloadHash);
        return new StartResult(validated.result(), created, validated.currentStep());
    }

    public void save(String idempotencyKey, Map<String, Object> result, int currentStep) {
        String status = String.valueOf(result.get("executionStatus"));
        int updated = jdbc.update("""
                UPDATE workflow_executions
                   SET execution_status = ?, current_step = ?, result_json = ?, updated_at = CURRENT_TIMESTAMP
                 WHERE idempotency_key = ?
                """, status, currentStep, serialize(result), idempotencyKey);
        if (updated != 1) {
            throw new IllegalStateException("Workflow execution record disappeared");
        }
    }

    public Optional<Map<String, Object>> find(String idempotencyKey) {
        return findStored(idempotencyKey).map(StoredExecution::result);
    }

    public List<Map<String, Object>> recentResults() {
        return jdbc.query("""
                SELECT result_json FROM workflow_executions
                 ORDER BY updated_at DESC
                 LIMIT 100
                """, (rs, rowNum) -> deserialize(rs.getString("result_json")));
    }

    @Override
    public void run(ApplicationArguments args) {
        recoverInterruptedExecutions();
    }

    public void recoverInterruptedExecutions() {
        List<StoredExecution> interrupted = jdbc.query("""
                SELECT idempotency_key, ins, payload_hash, execution_status, current_step, result_json
                  FROM workflow_executions
                 WHERE execution_status = 'EN_COURS'
                """, (rs, rowNum) -> new StoredExecution(
                rs.getString("idempotency_key"),
                rs.getString("ins"),
                rs.getString("payload_hash"),
                rs.getString("execution_status"),
                rs.getInt("current_step"),
                deserialize(rs.getString("result_json"))));

        for (StoredExecution execution : interrupted) {
            Map<String, Object> result = execution.result();
            result.put("executionStatus", "DEGRADE");
            result.put("recovery", "Reprise automatique arrêtée : l'issue de l'étape interrompue n'est pas confirmée.");
            markInterruptedStep(result, execution.currentStep());
            save(execution.idempotencyKey(), result, execution.currentStep());
        }
    }

    private void markInterruptedStep(Map<String, Object> result, int currentStep) {
        Object rawSteps = result.get("etapes");
        if (!(rawSteps instanceof List<?> steps)) {
            return;
        }
        for (Object rawStep : steps) {
            if (!(rawStep instanceof Map<?, ?> step)) {
                continue;
            }
            Object order = step.get("ordre");
            if (order instanceof Number number && number.intValue() == currentStep) {
                @SuppressWarnings("unchecked")
                Map<String, Object> mutableStep = (Map<String, Object>) step;
                mutableStep.put("statut", "INCONNU");
                mutableStep.put("detail", "Exécution interrompue; effet externe potentiellement appliqué, aucune relance automatique.");
            } else if ("EN_COURS".equals(step.get("statut"))) {
                @SuppressWarnings("unchecked")
                Map<String, Object> mutableStep = (Map<String, Object>) step;
                mutableStep.put("statut", "INCONNU");
                mutableStep.put("detail", "Exécution interrompue; issue non confirmée.");
            } else if ("PENDING".equals(step.get("statut"))) {
                @SuppressWarnings("unchecked")
                Map<String, Object> mutableStep = (Map<String, Object>) step;
                mutableStep.put("statut", "NON_EXECUTE");
            }
        }
    }

    private StartResult existing(StoredExecution execution, String ins, String payloadHash) {
        if (!execution.ins().equals(ins) || !execution.payloadHash().equals(payloadHash)) {
            throw new IdempotencyConflictException(
                    "L'identifiant d'alerte a déjà été utilisé avec une autre demande.");
        }
        return new StartResult(execution.result(), false, execution.currentStep());
    }

    private Optional<StoredExecution> findStored(String key) {
        List<StoredExecution> rows = jdbc.query("""
                SELECT idempotency_key, ins, payload_hash, execution_status, current_step, result_json
                  FROM workflow_executions
                 WHERE idempotency_key = ?
                """, (rs, rowNum) -> new StoredExecution(
                rs.getString("idempotency_key"),
                rs.getString("ins"),
                rs.getString("payload_hash"),
                rs.getString("execution_status"),
                rs.getInt("current_step"),
                deserialize(rs.getString("result_json"))), key);
        return rows.stream().findFirst();
    }

    private String serialize(Map<String, Object> result) {
        try {
            return objectMapper.writeValueAsString(result);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Workflow state could not be serialized", e);
        }
    }

    private Map<String, Object> deserialize(String json) {
        try {
            return objectMapper.readValue(json, MAP_TYPE);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Persisted workflow state could not be read", e);
        }
    }

    public record StartResult(Map<String, Object> result, boolean created, int currentStep) {}

    private record StoredExecution(
            String idempotencyKey,
            String ins,
            String payloadHash,
            String executionStatus,
            int currentStep,
            Map<String, Object> result) {}

    public static final class IdempotencyConflictException extends IllegalArgumentException {
        public IdempotencyConflictException(String message) {
            super(message);
        }
    }
}
