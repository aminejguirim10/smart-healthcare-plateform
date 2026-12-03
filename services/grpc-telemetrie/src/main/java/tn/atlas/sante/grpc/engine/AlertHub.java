package tn.atlas.sante.grpc.engine;

import tn.atlas.sante.grpc.gen.MedicalAlert;
import tn.atlas.sante.grpc.gen.VitalSign;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

@Component
public class AlertHub {

    private final Map<String, VitalSign> latest = new ConcurrentHashMap<>();
    private final List<MedicalAlert> history = new CopyOnWriteArrayList<>();
    private final List<Consumer<MedicalAlert>> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, String> activeAlertTypes = new ConcurrentHashMap<>();

    public void ingest(VitalSign vitals) {
        latest.put(vitals.getIns(), vitals);
        MedicalAlert candidate = evaluate(vitals);
        if (candidate == null) {
            activeAlertTypes.remove(vitals.getIns());
            return;
        }

        AtomicReference<MedicalAlert> newlyActive = new AtomicReference<>();
        activeAlertTypes.compute(vitals.getIns(), (ins, activeType) -> {
            if (candidate.getType().equals(activeType)) {
                return activeType;
            }
            newlyActive.set(candidate);
            return candidate.getType();
        });

        MedicalAlert alert = newlyActive.get();
        if (alert != null) {
            history.add(0, alert);
            listeners.forEach(listener -> listener.accept(alert));
        }
    }

    public VitalSign latest(String ins) {
        return latest.get(ins);
    }

    public Map<String, VitalSign> allLatest() {
        return latest;
    }

    public List<MedicalAlert> history() {
        return new ArrayList<>(history);
    }

    public void subscribe(Consumer<MedicalAlert> listener) {
        listeners.add(listener);
    }

    public void unsubscribe(Consumer<MedicalAlert> listener) {
        listeners.remove(listener);
    }

    private MedicalAlert evaluate(VitalSign v) {
        News2Scorer.Score news2 = News2Scorer.calculate(v);
        String type = null;
        String severity = "ELEVE";
        String message = null;
        if (v.getFallDetected()) {
            type = "CHUTE_DETECTEE";
            severity = "CRITIQUE";
            message = "Signal de chute détecté par le capteur " + v.getDeviceId();
        } else if (v.getHeartRate() >= 130 || v.getHeartRate() > 0 && v.getHeartRate() <= 40) {
            type = "CRISE_CARDIAQUE";
            severity = "CRITIQUE";
            message = "Fréquence cardiaque " + v.getHeartRate() + " bpm hors seuils (40-130)";
        } else if (v.getSpo2() > 0 && v.getSpo2() < 90) {
            type = "DETRESSE_RESPIRATOIRE";
            severity = "CRITIQUE";
            message = "SpO2 " + v.getSpo2() + "% sous le seuil de 90%";
        } else if (v.getSystolic() >= 180) {
            type = "HYPERTENSION_SEVERE";
            severity = "ELEVE";
            message = "PAS " + v.getSystolic() + " mmHg";
        } else if (v.getRespiratoryRate() >= 30) {
            type = "FREQUENCE_RESPIRATOIRE_ELEVEE";
            severity = "ELEVE";
            message = "FR " + v.getRespiratoryRate() + "/min au-dessus du seuil 30";
        } else if (news2.requiresEscalation()) {
            type = "ALERTE_NEWS2";
            severity = news2.severity();
            message = "Score NEWS2 " + news2.total() + "/20. " + String.join(", ",
                    news2.components().stream()
                            .filter(component -> component.points() > 0)
                            .map(component -> component.name() + " +" + component.points())
                            .toList());
        }
        if (type == null) {
            return null;
        }
        return MedicalAlert.newBuilder()
                .setId("AL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .setIns(v.getIns())
                .setType(type)
                .setSeverity(severity)
                .setMessage(message)
                .setVitals(v)
                .setTimestampMs(v.getTimestampMs())
                .setNews2Score(news2.total())
                .setNews2Complete(news2.complete())
                .addAllNews2Details(news2.details())
                .build();
    }
}
