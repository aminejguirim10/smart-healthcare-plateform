-- Synthetic Tunisian fixtures only; these identities and contact details are fictitious.
INSERT INTO portal_patients (ins, nom, prenom, telephone, email, adresse, ville, service_hospitalier)
VALUES
    ('90000001', 'Ben Salem', 'Amina', '+216 20 555 001', 'amina.bensalem@example.invalid', '12 rue fictive des Jasmins', 'Tunis', 'Cardiologie'),
    ('90000002', 'Trabelsi', 'Youssef', '+216 20 555 002', 'youssef.trabelsi@example.invalid', '8 avenue fictive de la Liberté', 'Sfax', 'Pneumologie'),
    ('90000003', 'Gharbi', 'Leila', '+216 20 555 003', 'leila.gharbi@example.invalid', '4 rue fictive des Oliviers', 'Sousse', 'Diabétologie'),
    ('90000004', 'Mansouri', 'Karim', '+216 20 555 004', 'karim.mansouri@example.invalid', '15 avenue fictive Habib-Bourguiba', 'Bizerte', 'Chirurgie'),
    ('90000005', 'Ben Amor', 'Nadia', '+216 20 555 005', 'nadia.benamor@example.invalid', '6 rue fictive des Écoles', 'Monastir', 'Urgences')
ON CONFLICT (ins) DO NOTHING;

-- Slots open on weekday business hours during the next calendar week.
INSERT INTO appointment_slots (slot_id, specialite, praticien, debut, disponible)
VALUES
    ('CR-101', 'cardio', 'Dr Salma Ben Youssef', (date_trunc('week', CURRENT_DATE)::date + 7) + TIME '09:00', TRUE),
    ('CR-102', 'cardio', 'Dr Salma Ben Youssef', (date_trunc('week', CURRENT_DATE)::date + 7) + TIME '11:00', TRUE),
    ('CR-103', 'cardio', 'Dr Salma Ben Youssef', (date_trunc('week', CURRENT_DATE)::date + 8) + TIME '10:00', TRUE),
    ('CR-104', 'pneumo', 'Dr Walid Kallel', (date_trunc('week', CURRENT_DATE)::date + 8) + TIME '10:00', TRUE),
    ('CR-105', 'pneumo', 'Dr Walid Kallel', (date_trunc('week', CURRENT_DATE)::date + 9) + TIME '13:00', TRUE),
    ('CR-106', 'diabete', 'Dr Rania Saidi', (date_trunc('week', CURRENT_DATE)::date + 9) + TIME '12:00', TRUE),
    ('CR-107', 'urgence', 'Dr Hichem Mansouri', (date_trunc('week', CURRENT_DATE)::date + 10) + TIME '08:30', TRUE),
    ('CR-108', 'urgence', 'Dr Hichem Mansouri', (date_trunc('week', CURRENT_DATE)::date + 10) + TIME '10:00', TRUE)
ON CONFLICT (slot_id) DO NOTHING;

INSERT INTO prescriptions
    (prescription_id, patient_ins, date_prescription, praticien, renouvelable, display_order)
VALUES
    ('ORD-441', '90000001', DATE '2026-10-12', 'Dr Salma Ben Youssef', '3 mois', 0),
    ('ORD-398', '90000001', DATE '2026-07-02', 'Dr Salma Ben Youssef', 'non', 1),
    ('ORD-512', '90000002', DATE '2026-09-18', 'Dr Walid Kallel', '1 mois', 0),
    ('ORD-220', '90000003', DATE '2026-11-01', 'Dr Rania Saidi', 'renouvelable', 0)
ON CONFLICT (prescription_id) DO NOTHING;

INSERT INTO prescription_medications (prescription_id, ordinal, medicament)
VALUES
    ('ORD-441', 0, 'Bisoprolol 2,5 mg'),
    ('ORD-441', 1, 'Acide acétylsalicylique 75 mg'),
    ('ORD-441', 2, 'Ramipril 5 mg'),
    ('ORD-398', 0, 'Furosémide 40 mg'),
    ('ORD-512', 0, 'Salbutamol inhalé, si besoin'),
    ('ORD-512', 1, 'Tiotropium 18 µg'),
    ('ORD-220', 0, 'Metformine 1000 mg'),
    ('ORD-220', 1, 'Sitagliptine 100 mg')
ON CONFLICT (prescription_id, ordinal) DO NOTHING;
