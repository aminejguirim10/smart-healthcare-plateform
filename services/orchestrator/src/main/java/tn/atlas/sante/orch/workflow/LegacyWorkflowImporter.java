package tn.atlas.sante.orch.workflow;

import org.h2.jdbcx.JdbcDataSource;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@Component
@Order(1)
public class LegacyWorkflowImporter implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LegacyWorkflowImporter.class);
    private static final Path LEGACY_DATABASE = Path.of("/app/data/orchestrator-workflow.mv.db");
    private final JdbcTemplate target;
    private final String legacyPassword;

    public LegacyWorkflowImporter(
            JdbcTemplate target,
            @Value("${legacy.workflow.db-password:}") String legacyPassword) {
        this.target = target;
        this.legacyPassword = legacyPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!Files.isRegularFile(LEGACY_DATABASE)) {
            return;
        }

        JdbcDataSource legacyDataSource = new JdbcDataSource();
        legacyDataSource.setURL("jdbc:h2:file:/app/data/orchestrator-workflow;IFEXISTS=TRUE;ACCESS_MODE_DATA=r");
        legacyDataSource.setUser("sa");
        legacyDataSource.setPassword(legacyPassword);
        JdbcTemplate legacy = new JdbcTemplate(legacyDataSource);
        Integer tableCount;
        try {
            tableCount = legacy.queryForObject("""
                    SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES
                     WHERE TABLE_NAME = 'WORKFLOW_EXECUTIONS'
                    """, Integer.class);
        } catch (DataAccessException exception) {
            if (!hasAuthenticationFailure(exception)) {
                throw exception;
            }
            log.warn("Legacy H2 workflow import skipped: credentials were rejected; "
                    + "the source volume is preserved. Set LEGACY_WORKFLOW_DB_PASSWORD to retry.");
            return;
        }
        if (tableCount == null || tableCount == 0) {
            return;
        }

        List<LegacyExecution> executions = legacy.query("""
                SELECT idempotency_key, ins, payload_hash, execution_status, current_step, result_json,
                       created_at, updated_at
                  FROM workflow_executions
                """, (rs, row) -> new LegacyExecution(
                rs.getString("idempotency_key"),
                rs.getString("ins"),
                rs.getString("payload_hash"),
                rs.getString("execution_status"),
                rs.getInt("current_step"),
                rs.getString("result_json"),
                rs.getTimestamp("created_at").toLocalDateTime(),
                rs.getTimestamp("updated_at").toLocalDateTime()));

        for (LegacyExecution execution : executions) {
            target.update("""
                    INSERT INTO workflow_executions
                        (idempotency_key, ins, payload_hash, execution_status, current_step,
                         result_json, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (idempotency_key) DO NOTHING
                    """, execution.idempotencyKey(), execution.ins(), execution.payloadHash(),
                    execution.executionStatus(), execution.currentStep(), execution.resultJson(),
                    execution.createdAt(), execution.updatedAt());
        }
    }

    private boolean hasAuthenticationFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.h2.jdbc.JdbcSQLInvalidAuthorizationSpecException) {
                return true;
            }
        }
        return false;
    }

    private record LegacyExecution(
            String idempotencyKey,
            String ins,
            String payloadHash,
            String executionStatus,
            int currentStep,
            String resultJson,
            java.time.LocalDateTime createdAt,
            java.time.LocalDateTime updatedAt) {}
}
