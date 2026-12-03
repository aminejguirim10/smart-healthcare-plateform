CREATE TABLE dashboard_dossiers (
    ins VARCHAR(32) PRIMARY KEY,
    dossier_json TEXT NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
