ALTER TABLE idempotency_records
    DROP CONSTRAINT idempotency_records_appointment_id_fkey;

ALTER TABLE idempotency_records
    ADD CONSTRAINT idempotency_records_appointment_fk
        FOREIGN KEY (appointment_id)
        REFERENCES appointments(appointment_id)
        ON DELETE SET NULL;
