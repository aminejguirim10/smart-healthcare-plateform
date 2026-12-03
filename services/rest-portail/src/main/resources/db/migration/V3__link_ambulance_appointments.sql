ALTER TABLE idempotency_records
    ADD COLUMN appointment_id VARCHAR(32) NULL REFERENCES appointments(appointment_id);

CREATE INDEX idempotency_records_mission_idx
    ON idempotency_records(mission_id);
