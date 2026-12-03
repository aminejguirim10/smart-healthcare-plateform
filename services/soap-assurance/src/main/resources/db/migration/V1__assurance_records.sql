CREATE TABLE assurance_records (
    ins VARCHAR(32) PRIMARY KEY,
    droits_actuels_json TEXT NOT NULL,
    droits_anterieurs_json TEXT,
    historique_json TEXT NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
