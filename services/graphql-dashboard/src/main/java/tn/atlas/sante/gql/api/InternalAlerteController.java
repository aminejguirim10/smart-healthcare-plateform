package tn.atlas.sante.gql.api;

import tn.atlas.sante.gql.model.Records.Alerte;
import tn.atlas.sante.gql.model.Records.ConstantesVitales;
import tn.atlas.sante.gql.model.Records.DossierMedical;
import tn.atlas.sante.gql.store.DossierStore;
import tn.atlas.sante.gql.security.PatientAccessPolicy;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;

@RestController
public class InternalAlerteController {

    private final DossierStore store;
    private final PatientAccessPolicy patientAccess;

    public InternalAlerteController(DossierStore store, PatientAccessPolicy patientAccess) {
        this.store = store;
        this.patientAccess = patientAccess;
    }

    @PostMapping("/internal/alertes")
    public DossierMedical ingest(@RequestBody Map<String, Object> body) {
        String ins = String.valueOf(body.get("ins"));
        patientAccess.requireAccess(ins);
        @SuppressWarnings("unchecked")
        Map<String, Object> a = (Map<String, Object>) body.get("alerte");
        @SuppressWarnings("unchecked")
        Map<String, Object> c = (Map<String, Object>) body.get("constantes");
        Alerte alerte = new Alerte(
                String.valueOf(a.get("id")),
                String.valueOf(a.get("type")),
                String.valueOf(a.get("gravite")),
                String.valueOf(a.get("message")),
                String.valueOf(a.get("horodatage")),
                toInt(a.getOrDefault("news2Score", 0)),
                Boolean.TRUE.equals(a.get("news2Complete")),
                toStringList(a.get("news2Details")));
        ConstantesVitales constantes = new ConstantesVitales(
                String.valueOf(c.get("horodatage")),
                toInt(c.get("frequenceCardiaque")),
                toInt(c.get("saturation")),
                toInt(c.get("tensionSys")),
                toInt(c.get("tensionDia")),
                toDouble(c.get("temperature")),
                toInt(c.get("frequenceRespiratoire")),
                Boolean.TRUE.equals(c.get("chuteDetectee")));
        store.enrichirAlerte(ins, alerte, constantes);
        return store.patient(ins);
    }

    @PostMapping("/internal/alertes/{alertId}/compensate")
    public Map<String, Boolean> compensate(
            @PathVariable String alertId, @RequestBody Map<String, String> body) {
        String ins = body.get("ins");
        patientAccess.requireAccess(ins);
        return Map.of("compensated", store.compenserAlerte(ins, alertId));
    }

    private int toInt(Object o) {
        return o instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(o));
    }

    private double toDouble(Object o) {
        return o instanceof Number n ? n.doubleValue() : Double.parseDouble(String.valueOf(o));
    }

    private List<String> toStringList(Object value) {
        if (value instanceof List<?> values) {
            return values.stream().map(String::valueOf).toList();
        }
        return List.of();
    }
}
