package tn.atlas.sante.grpc.api;

import tn.atlas.sante.grpc.engine.AlertHub;
import tn.atlas.sante.grpc.engine.News2Scorer;
import tn.atlas.sante.grpc.security.PatientAccessPolicy;
import tn.atlas.sante.grpc.gen.MedicalAlert;
import tn.atlas.sante.grpc.gen.VitalSign;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/telemetrie")
public class SnapshotController {

    private final AlertHub hub;
    private final PatientAccessPolicy patientAccess;

    public SnapshotController(AlertHub hub, PatientAccessPolicy patientAccess) {
        this.hub = hub;
        this.patientAccess = patientAccess;
    }

    @GetMapping("/vitals")
    public Map<String, Object> vitals() {
        Map<String, Object> out = new LinkedHashMap<>();
        hub.allLatest().forEach((ins, v) -> {
            if (patientAccess.canAccess(ins)) {
                out.put(ins, toMap(v));
            }
        });
        return out;
    }

    @GetMapping("/vitals/{ins}")
    public Map<String, Object> vital(@PathVariable String ins) {
        patientAccess.requireAccess(ins);
        VitalSign v = hub.latest(ins);
        return v == null ? Map.of() : toMap(v);
    }

    @GetMapping("/alertes")
    public List<Map<String, Object>> alertes() {
        return hub.history().stream()
                .filter(alert -> patientAccess.canAccess(alert.getIns()))
                .map(this::toMap).toList();
    }

    private Map<String, Object> toMap(VitalSign v) {
        News2Scorer.Score news2 = News2Scorer.calculate(v);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ins", v.getIns());
        result.put("deviceId", v.getDeviceId());
        result.put("timestampMs", v.getTimestampMs());
        result.put("heartRate", v.getHeartRate());
        result.put("spo2", v.getSpo2());
        result.put("systolic", v.getSystolic());
        result.put("diastolic", v.getDiastolic());
        result.put("temperature", v.getTemperature());
        result.put("respiratoryRate", v.getRespiratoryRate());
        result.put("fallDetected", v.getFallDetected());
        result.put("supplementalOxygen", v.getSupplementalOxygen());
        result.put("alteredMentalStatus", v.getAlteredMentalStatus());
        result.put("news2Score", news2.total());
        result.put("news2Complete", news2.complete());
        result.put("news2Details", news2.details());
        return result;
    }

    private Map<String, Object> toMap(MedicalAlert a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("ins", a.getIns());
        m.put("type", a.getType());
        m.put("severity", a.getSeverity());
        m.put("message", a.getMessage());
        m.put("timestampMs", a.getTimestampMs());
        m.put("vitals", toMap(a.getVitals()));
        m.put("news2Score", a.getNews2Score());
        m.put("news2Complete", a.getNews2Complete());
        m.put("news2Details", a.getNews2DetailsList());
        return m;
    }
}
