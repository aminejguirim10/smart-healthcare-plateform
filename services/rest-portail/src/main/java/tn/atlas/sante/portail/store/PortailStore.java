package tn.atlas.sante.portail.store;

import tn.atlas.sante.portail.model.Models.AmbulanceMission;
import tn.atlas.sante.portail.model.Models.Creneau;
import tn.atlas.sante.portail.model.Models.Ordonnance;
import tn.atlas.sante.portail.model.Models.PatientProfil;
import tn.atlas.sante.portail.model.Models.PatientUpdate;
import tn.atlas.sante.portail.model.Models.RendezVous;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class PortailStore {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    private static final RowMapper<PatientProfil> PATIENT_MAPPER = (rs, row) -> new PatientProfil(
            rs.getString("ins"),
            rs.getString("nom"),
            rs.getString("prenom"),
            rs.getString("telephone"),
            rs.getString("email"),
            rs.getString("adresse"),
            rs.getString("ville"),
            rs.getString("service_hospitalier"));

    private static final RowMapper<Creneau> SLOT_MAPPER = (rs, row) -> new Creneau(
            rs.getString("slot_id"),
            rs.getString("specialite"),
            rs.getString("praticien"),
            rs.getTimestamp("debut").toLocalDateTime().format(FMT),
            rs.getBoolean("disponible"));

    private static final RowMapper<RendezVous> APPOINTMENT_MAPPER = (rs, row) -> new RendezVous(
            rs.getString("appointment_id"),
            rs.getString("patient_ins"),
            rs.getString("slot_id"),
            rs.getString("specialite"),
            rs.getString("praticien"),
            rs.getTimestamp("debut").toLocalDateTime().format(FMT),
            rs.getString("motif"),
            rs.getString("statut"));

    private static final RowMapper<AmbulanceMission> MISSION_MAPPER = (rs, row) -> new AmbulanceMission(
            rs.getString("mission_id"),
            rs.getString("patient_ins"),
            rs.getString("priorite"),
            rs.getString("destination"),
            rs.getString("statut"),
            rs.getString("eta_minutes"),
            rs.getObject("horodatage", OffsetDateTime.class).toString());

    private final JdbcTemplate jdbc;

    public PortailStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<PatientProfil> allPatients() {
        return jdbc.query("SELECT * FROM portal_patients ORDER BY ins", PATIENT_MAPPER);
    }

    public PatientProfil getPatient(String ins) {
        return jdbc.query("SELECT * FROM portal_patients WHERE ins = ?", PATIENT_MAPPER, ins)
                .stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Patient introuvable"));
    }

    @Transactional
    public PatientProfil updatePatient(String ins, PatientUpdate update) {
        PatientProfil current = getPatient(ins);
        PatientProfil next = new PatientProfil(
                ins,
                current.nom(),
                current.prenom(),
                nz(update.telephone(), current.telephone()),
                nz(update.email(), current.email()),
                nz(update.adresse(), current.adresse()),
                nz(update.ville(), current.ville()),
                current.serviceHospitalier());
        jdbc.update("""
                UPDATE portal_patients
                SET telephone = ?, email = ?, adresse = ?, ville = ?
                WHERE ins = ?
                """, next.telephone(), next.email(), next.adresse(), next.ville(), ins);
        return next;
    }

    public List<Creneau> creneaux(String specialite) {
        if (specialite == null || specialite.isBlank()) {
            return jdbc.query("SELECT * FROM appointment_slots ORDER BY debut, slot_id", SLOT_MAPPER);
        }
        return jdbc.query("""
                SELECT * FROM appointment_slots
                WHERE lower(specialite) = lower(?)
                ORDER BY debut, slot_id
                """, SLOT_MAPPER, specialite);
    }

    public List<RendezVous> rdvs(String ins) {
        String sql = appointmentQuery() + (ins == null ? "" : " WHERE a.patient_ins = ?")
                + " ORDER BY a.created_at DESC, a.appointment_id DESC";
        if (ins == null) {
            return jdbc.query(sql, APPOINTMENT_MAPPER);
        }
        return jdbc.query(sql, APPOINTMENT_MAPPER, ins);
    }

    public RendezVous getRdv(String id) {
        return findAppointment(id, false);
    }

    @Transactional
    public RendezVous creerRdv(String ins, String creneauId, String motif) {
        getPatient(ins);
        Creneau slot = findSlot(creneauId);
        if (slot == null || !slot.disponible() || reserveSlot(creneauId) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Créneau indisponible");
        }
        String id = nextId("RDV-");
        jdbc.update("""
                INSERT INTO appointments (appointment_id, patient_ins, slot_id, motif, statut)
                VALUES (?, ?, ?, ?, ?)
                """, id, ins, creneauId, motif, "CONFIRME");
        return appointment(id);
    }

    @Transactional
    public RendezVous modifierRdv(String id, String creneauId, String motif) {
        RendezVous current = findAppointment(id, true);
        Creneau next = creneauId == null || creneauId.isBlank() ? null : findSlot(creneauId);
        if (next == null || (!creneauId.equals(current.creneauId())
                && (!next.disponible() || reserveSlot(creneauId) == 0))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Nouveau créneau indisponible");
        }

        if (!creneauId.equals(current.creneauId())) {
            jdbc.update("UPDATE appointment_slots SET disponible = TRUE WHERE slot_id = ?",
                    current.creneauId());
        }
        jdbc.update("""
                UPDATE appointments
                SET slot_id = ?, motif = ?, statut = ?
                WHERE appointment_id = ?
                """, creneauId, motif != null ? motif : current.motif(), "MODIFIE", id);
        return appointment(id);
    }

    @Transactional
    public void annulerRdv(String id) {
        RendezVous current = findAppointment(id, true);
        jdbc.update("DELETE FROM appointments WHERE appointment_id = ?", id);
        jdbc.update("UPDATE appointment_slots SET disponible = TRUE WHERE slot_id = ?",
                current.creneauId());
    }

    public List<Ordonnance> ordonnances(String ins) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT prescription_id, patient_ins, date_prescription, praticien, renouvelable
                FROM prescriptions
                WHERE patient_ins = ?
                ORDER BY date_prescription DESC, prescription_id DESC
                """, ins);
        List<Ordonnance> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            String id = (String) row.get("prescription_id");
            List<String> medications = jdbc.queryForList("""
                    SELECT medicament FROM prescription_medications
                    WHERE prescription_id = ?
                    ORDER BY ordinal
                    """, String.class, id);
            result.add(new Ordonnance(
                    id,
                    (String) row.get("patient_ins"),
                    row.get("date_prescription").toString(),
                    (String) row.get("praticien"),
                    medications,
                    (String) row.get("renouvelable")));
        }
        return result;
    }

    @Transactional
    public AmbulanceMission declencherAmbulance(
            String ins, String priorite, String motif, String idempotencyKey) {
        DispatchPayload request = new DispatchPayload(ins, priorite, motif);
        boolean hasIdempotencyKey = idempotencyKey != null && !idempotencyKey.isBlank();
        String missionId = nextId("AMB-");

        if (hasIdempotencyKey) {
            IdempotentDispatch existing = findDispatch(idempotencyKey);
            if (existing != null) {
                if (!existing.request().equals(request)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "La clé Idempotency-Key a déjà été utilisée avec une autre demande");
                }
                return existing.mission();
            }
        }

        getPatient(ins);
        if (hasIdempotencyKey) {
            int reserved = jdbc.update("""
                    INSERT INTO idempotency_records
                        (idempotency_key, patient_ins, priorite, motif, mission_id)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (idempotency_key) DO NOTHING
                    """, idempotencyKey, ins, priorite, motif, missionId);
            if (reserved == 0) {
                IdempotentDispatch existing = findDispatch(idempotencyKey);
                if (existing == null) {
                    throw new IllegalStateException("Idempotency record disappeared during dispatch");
                }
                if (!existing.request().equals(request)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "La clé Idempotency-Key a déjà été utilisée avec une autre demande");
                }
                return existing.mission();
            }
        }

        AmbulanceMission mission = createMission(missionId, ins, priorite);
        if (motif != null && !motif.isBlank()) {
            Creneau slot = creneaux("urgence").stream()
                    .filter(Creneau::disponible)
                    .findFirst()
                    .orElseGet(() -> addCreneau("urgence", "Dr Hichem Mansouri",
                            LocalDateTime.now().plusMinutes(15)));
            RendezVous appointment = creerRdv(ins, slot.id(), "Admission post-alerte: " + motif);
            if (hasIdempotencyKey) {
                jdbc.update("""
                        UPDATE idempotency_records
                           SET appointment_id = ?
                         WHERE idempotency_key = ?
                        """, appointment.id(), idempotencyKey);
            }
        }
        return mission;
    }

    public List<AmbulanceMission> ambulances() {
        return jdbc.query("""
                SELECT * FROM ambulance_missions
                ORDER BY horodatage, mission_id
                """, MISSION_MAPPER);
    }

    public AmbulanceMission getAmbulance(String id) {
        return jdbc.query("SELECT * FROM ambulance_missions WHERE mission_id = ?", MISSION_MAPPER, id)
                .stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mission introuvable"));
    }

    @Transactional
    public AmbulanceMission annulerAmbulance(String id) {
        AmbulanceMission current = getAmbulance(id);
        if ("ANNULEE".equals(current.statut())) {
            return current;
        }
        if (!"EN_ROUTE".equals(current.statut())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La mission ne peut plus être annulée");
        }

        jdbc.update("""
                UPDATE ambulance_missions
                   SET statut = 'ANNULEE'
                 WHERE mission_id = ? AND statut = 'EN_ROUTE'
                """, id);

        List<String> appointmentIds = jdbc.queryForList("""
                SELECT appointment_id FROM idempotency_records
                 WHERE mission_id = ? AND appointment_id IS NOT NULL
                """, String.class, id);
        for (String appointmentId : appointmentIds) {
            List<RendezVous> appointments = jdbc.query(
                    appointmentQuery() + " WHERE a.appointment_id = ? FOR UPDATE OF a",
                    APPOINTMENT_MAPPER, appointmentId);
            if (!appointments.isEmpty()) {
                jdbc.update("DELETE FROM appointments WHERE appointment_id = ?", appointmentId);
                jdbc.update("UPDATE appointment_slots SET disponible = TRUE WHERE slot_id = ?",
                        appointments.get(0).creneauId());
            }
        }
        return getAmbulance(id);
    }

    private AmbulanceMission createMission(String id, String ins, String priorite) {
        int eta = "CRITIQUE".equalsIgnoreCase(priorite) ? 8 : 18;
        Timestamp now = Timestamp.from(OffsetDateTime.now().toInstant());
        jdbc.update("""
                INSERT INTO ambulance_missions
                    (mission_id, patient_ins, priorite, destination, statut, eta_minutes, horodatage)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, ins, priorite, "CHU Atlas - Urgences", "EN_ROUTE", String.valueOf(eta), now);
        return jdbc.query("SELECT * FROM ambulance_missions WHERE mission_id = ?", MISSION_MAPPER, id)
                .get(0);
    }

    private IdempotentDispatch findDispatch(String key) {
        List<IdempotentDispatch> dispatches = jdbc.query("""
                SELECT i.patient_ins AS request_ins, i.priorite AS request_priorite,
                       i.motif AS request_motif, m.*
                FROM idempotency_records i
                JOIN ambulance_missions m ON m.mission_id = i.mission_id
                WHERE i.idempotency_key = ?
                """, (rs, row) -> new IdempotentDispatch(
                new DispatchPayload(rs.getString("request_ins"), rs.getString("request_priorite"),
                        rs.getString("request_motif")),
                MISSION_MAPPER.mapRow(rs, row)), key);
        return dispatches.stream().findFirst().orElse(null);
    }

    private RendezVous appointment(String id) {
        return jdbc.query(appointmentQuery() + " WHERE a.appointment_id = ?", APPOINTMENT_MAPPER, id)
                .stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Rendez-vous introuvable"));
    }

    private RendezVous findAppointment(String id, boolean lock) {
        String suffix = lock ? " FOR UPDATE OF a" : "";
        return jdbc.query(appointmentQuery() + " WHERE a.appointment_id = ?" + suffix,
                        APPOINTMENT_MAPPER, id)
                .stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Rendez-vous introuvable"));
    }

    private String appointmentQuery() {
        return """
                SELECT a.appointment_id, a.patient_ins, a.slot_id, a.motif, a.statut,
                       s.specialite, s.praticien, s.debut
                FROM appointments a
                JOIN appointment_slots s ON s.slot_id = a.slot_id
                """;
    }

    private Creneau findSlot(String id) {
        return jdbc.query("SELECT * FROM appointment_slots WHERE slot_id = ?", SLOT_MAPPER, id)
                .stream()
                .findFirst()
                .orElse(null);
    }

    private int reserveSlot(String id) {
        return jdbc.update("""
                UPDATE appointment_slots
                SET disponible = FALSE
                WHERE slot_id = ? AND disponible = TRUE
                """, id);
    }

    private Creneau addCreneau(String specialite, String praticien, LocalDateTime debut) {
        String id = nextId("CR-");
        jdbc.update("""
                INSERT INTO appointment_slots (slot_id, specialite, praticien, debut, disponible)
                VALUES (?, ?, ?, ?, TRUE)
                """, id, specialite, praticien, Timestamp.valueOf(debut));
        return findSlot(id);
    }

    private String nextId(String prefix) {
        Long sequence = jdbc.queryForObject("SELECT nextval('portal_identifier_seq')", Long.class);
        return prefix + sequence;
    }

    private String nz(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private record IdempotentDispatch(DispatchPayload request, AmbulanceMission mission) {}
    private record DispatchPayload(String ins, String priorite, String motif) {}
}
