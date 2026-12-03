package tn.atlas.sante.portail.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import tn.atlas.sante.portail.model.Models.AmbulanceMission;
import tn.atlas.sante.portail.model.Models.AmbulanceRequest;
import tn.atlas.sante.portail.model.Models.Creneau;
import tn.atlas.sante.portail.model.Models.Ordonnance;
import tn.atlas.sante.portail.model.Models.PatientProfil;
import tn.atlas.sante.portail.model.Models.PatientUpdate;
import tn.atlas.sante.portail.model.Models.RendezVous;
import tn.atlas.sante.portail.model.Models.RendezVousRequest;
import tn.atlas.sante.portail.store.PortailStore;
import tn.atlas.sante.portail.security.PatientAccessPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@Tag(name = "Portail patient", description = "Profil, rendez-vous, ordonnances et urgences")
public class PortailController {

    private final PortailStore store;
    private final PatientAccessPolicy patientAccess;

    public PortailController(PortailStore store, PatientAccessPolicy patientAccess) {
        this.store = store;
        this.patientAccess = patientAccess;
    }

    @GetMapping("/patients")
    @Operation(summary = "Lister les patients")
    public List<PatientProfil> patients(Authentication authentication) {
        return store.allPatients().stream()
                .filter(patient -> patientAccess.canAccess(authentication, patient.ins()))
                .toList();
    }

    @GetMapping("/patients/{ins}")
    public PatientProfil patient(@PathVariable String ins, Authentication authentication) {
        patientAccess.requireAccess(authentication, ins);
        return store.getPatient(ins);
    }

    @PatchMapping("/patients/{ins}")
    @Operation(summary = "Mettre à jour le profil patient")
    public PatientProfil update(@PathVariable String ins, @RequestBody PatientUpdate body,
                                Authentication authentication) {
        patientAccess.requireAccess(authentication, ins);
        return store.updatePatient(ins, body);
    }

    @GetMapping("/creneaux")
    public List<Creneau> creneaux(@RequestParam(required = false) String specialite) {
        return store.creneaux(specialite);
    }

    @GetMapping("/rendez-vous")
    public List<RendezVous> rdvs(@RequestParam(required = false) String ins, Authentication authentication) {
        if (ins != null) {
            patientAccess.requireAccess(authentication, ins);
            return store.rdvs(ins);
        }
        return store.rdvs(null).stream()
                .filter(rendezVous -> patientAccess.canAccess(authentication, rendezVous.ins()))
                .toList();
    }

    @PostMapping("/rendez-vous")
    public RendezVous creer(@Valid @RequestBody RendezVousRequest req, Authentication authentication) {
        patientAccess.requireAccess(authentication, req.ins());
        return store.creerRdv(req.ins(), req.creneauId(), req.motif());
    }

    @PutMapping("/rendez-vous/{id}")
    public RendezVous modifier(@PathVariable String id, @RequestBody Map<String, String> body,
                               Authentication authentication) {
        patientAccess.requireAccess(authentication, store.getRdv(id).ins());
        return store.modifierRdv(id, body.get("creneauId"), body.get("motif"));
    }

    @DeleteMapping("/rendez-vous/{id}")
    public void annuler(@PathVariable String id, Authentication authentication) {
        patientAccess.requireAccess(authentication, store.getRdv(id).ins());
        store.annulerRdv(id);
    }

    @GetMapping("/ordonnances")
    public List<Ordonnance> ordonnances(@RequestParam String ins, Authentication authentication) {
        patientAccess.requireAccess(authentication, ins);
        return store.ordonnances(ins);
    }

    @PostMapping("/urgences/ambulance")
    @Operation(summary = "Déclencher une ambulance et réserver un créneau d'urgence")
    public AmbulanceMission ambulance(
            @Valid @RequestBody AmbulanceRequest req,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            Authentication authentication) {
        patientAccess.requireAccess(authentication, req.ins());
        return store.declencherAmbulance(req.ins(), req.priorite(), req.motif(), idempotencyKey);
    }

    @GetMapping("/urgences/ambulance")
    public List<AmbulanceMission> missions(Authentication authentication) {
        return store.ambulances().stream()
                .filter(mission -> patientAccess.canAccess(authentication, mission.ins()))
                .toList();
    }

    @PostMapping("/urgences/ambulance/{id}/annuler")
    public AmbulanceMission annulerAmbulance(@PathVariable String id, Authentication authentication) {
        patientAccess.requireAccess(authentication, store.getAmbulance(id).ins());
        return store.annulerAmbulance(id);
    }
}
