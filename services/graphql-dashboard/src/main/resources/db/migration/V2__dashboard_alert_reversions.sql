CREATE TABLE dashboard_alert_reversions (
    ins VARCHAR(32) NOT NULL,
    alert_id VARCHAR(128) NOT NULL,
    prior_dossier_json TEXT NOT NULL,
    reverted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (ins, alert_id)
);
