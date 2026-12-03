CREATE SEQUENCE portal_identifier_seq START WITH 109;

CREATE TABLE portal_patients (
    ins VARCHAR(32) PRIMARY KEY,
    nom VARCHAR(100) NOT NULL,
    prenom VARCHAR(100) NOT NULL,
    telephone VARCHAR(40),
    email VARCHAR(200),
    adresse VARCHAR(250),
    ville VARCHAR(100),
    service_hospitalier VARCHAR(100) NOT NULL
);

CREATE TABLE appointment_slots (
    slot_id VARCHAR(32) PRIMARY KEY,
    specialite VARCHAR(100) NOT NULL,
    praticien VARCHAR(150) NOT NULL,
    debut TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    disponible BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE appointments (
    appointment_id VARCHAR(32) PRIMARY KEY,
    patient_ins VARCHAR(32) NOT NULL REFERENCES portal_patients(ins),
    slot_id VARCHAR(32) NOT NULL UNIQUE REFERENCES appointment_slots(slot_id),
    motif TEXT NOT NULL,
    statut VARCHAR(40) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE prescriptions (
    prescription_id VARCHAR(32) PRIMARY KEY,
    patient_ins VARCHAR(32) NOT NULL REFERENCES portal_patients(ins),
    date_prescription DATE NOT NULL,
    praticien VARCHAR(150) NOT NULL,
    renouvelable VARCHAR(100) NOT NULL,
    display_order SMALLINT NOT NULL
);

CREATE TABLE prescription_medications (
    prescription_id VARCHAR(32) NOT NULL REFERENCES prescriptions(prescription_id) ON DELETE CASCADE,
    ordinal SMALLINT NOT NULL CHECK (ordinal >= 0),
    medicament VARCHAR(200) NOT NULL,
    PRIMARY KEY (prescription_id, ordinal)
);

CREATE TABLE ambulance_missions (
    mission_id VARCHAR(32) PRIMARY KEY,
    patient_ins VARCHAR(32) NOT NULL REFERENCES portal_patients(ins),
    priorite VARCHAR(40) NOT NULL,
    destination VARCHAR(200) NOT NULL,
    statut VARCHAR(40) NOT NULL,
    eta_minutes VARCHAR(20) NOT NULL,
    horodatage TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE idempotency_records (
    idempotency_key VARCHAR(255) PRIMARY KEY,
    patient_ins VARCHAR(32) NOT NULL REFERENCES portal_patients(ins),
    priorite VARCHAR(40) NOT NULL,
    motif TEXT,
    mission_id VARCHAR(32) NOT NULL UNIQUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT idempotency_mission_fk
        FOREIGN KEY (mission_id) REFERENCES ambulance_missions(mission_id)
        DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX appointments_patient_idx ON appointments(patient_ins);
CREATE INDEX ambulance_missions_patient_idx ON ambulance_missions(patient_ins);
CREATE INDEX appointment_slots_specialty_date_idx ON appointment_slots(specialite, debut);
