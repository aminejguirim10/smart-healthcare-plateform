CREATE TABLE IF NOT EXISTS workflow_executions (
    idempotency_key VARCHAR(80) PRIMARY KEY,
    ins VARCHAR(128) NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    execution_status VARCHAR(24) NOT NULL,
    current_step INTEGER NOT NULL,
    result_json CLOB NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
