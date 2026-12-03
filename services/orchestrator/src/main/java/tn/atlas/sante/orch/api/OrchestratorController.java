package tn.atlas.sante.orch.api;

import tn.atlas.sante.orch.soap.SoapModels;
import tn.atlas.sante.orch.workflow.AlertListener;
import tn.atlas.sante.orch.workflow.PriseEnChargeService;
import tn.atlas.sante.orch.security.PatientAccessPolicy;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

@RestController
@RequestMapping("/api/orchestrateur")
@CrossOrigin
public class OrchestratorController {

    private final PriseEnChargeService workflow;
    private final AlertListener listener;
    private final SoapModels.DossierPatientPort soap;
    private final PatientAccessPolicy patientAccess;

    public OrchestratorController(PriseEnChargeService workflow, AlertListener listener,
                                  SoapModels.DossierPatientPort soap, PatientAccessPolicy patientAccess) {
        this.workflow = workflow;
        this.listener = listener;
        this.soap = soap;
        this.patientAccess = patientAccess;
    }

    @PostMapping("/prise-en-charge/{ins}")
    public Map<String, Object> run(@PathVariable String ins, @RequestBody(required = false) Map<String, Object> body) {
        patientAccess.requireAccess(ins);
        Map<String, Object> alerte = body != null ? body : Map.of(
                "id", "AL-MANUEL",
                "type", "SIMULATION",
                "severity", "CRITIQUE",
                "message", "Déclenchement manuel depuis le poste de régulation",
                "vitals", Map.of("heartRate", 142, "spo2", 86, "systolic", 188, "diastolic", 110, "temperature", 37.8, "respiratoryRate", 28)
        );
        Map<String, Object> result = workflow.executer(ins, alerte);
        listener.journal().add(0, result);
        return result;
    }

    @GetMapping("/journal")
    public CopyOnWriteArrayList<Map<String, Object>> journal() {
        return listener.journal();
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        SseEmitter emitter = new SseEmitter(0L);
        Consumer<Map<String, Object>> consumer = event -> {
            try {
                emitter.send(SseEmitter.event().name("prise-en-charge").data(event));
            } catch (Exception e) {
                emitter.complete();
            }
        };
        listener.onEvent(consumer);
        emitter.onCompletion(() -> listener.offEvent(consumer));
        emitter.onTimeout(() -> listener.offEvent(consumer));
        return emitter;
    }

    @GetMapping("/soap/droits/{ins}")
    public SoapModels.DroitsCnam droits(@PathVariable String ins, @RequestParam(defaultValue = "CS") String codeActe) {
        patientAccess.requireAccess(ins);
        return soap.verifierDroitsCNAM(ins, codeActe);
    }

    @PostMapping("/soap/feuille/{ins}")
    public SoapModels.FeuilleDeSoins feuille(@PathVariable String ins, @RequestBody SoapModels.ActeMedical acte) {
        patientAccess.requireAccess(ins);
        return soap.emettreFeuilleDeSoins(ins, acte);
    }

    @GetMapping("/soap/historique/{ins}")
    public SoapModels.HistoriqueSoins historique(@PathVariable String ins) {
        patientAccess.requireAccess(ins);
        return soap.consulterHistorique(ins);
    }

    @GetMapping("/soap/garanties/{ins}")
    public SoapModels.ComparaisonGaranties garanties(@PathVariable String ins) {
        patientAccess.requireAccess(ins);
        return soap.comparerGaranties(ins);
    }
}
