package tn.atlas.sante.grpc.engine;

import tn.atlas.sante.grpc.gen.VitalSign;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AlertHubTest {

    @Test
    void publishesOnlyOnCriticalStateTransitions() {
        AlertHub hub = new AlertHub();
        AtomicInteger notifications = new AtomicInteger();
        hub.subscribe(alert -> notifications.incrementAndGet());

        hub.ingest(vitals(142));
        hub.ingest(vitals(146));
        assertEquals(1, hub.history().size());
        assertEquals(1, notifications.get());

        hub.ingest(vitals(82));
        hub.ingest(vitals(139));
        assertEquals(2, hub.history().size());
        assertEquals(2, notifications.get());
    }

    @Test
    void identifiesFallsFromTheSensorSignal() {
        AlertHub hub = new AlertHub();

        hub.ingest(vitals(82).toBuilder().setFallDetected(true).build());

        assertEquals("CHUTE_DETECTEE", hub.history().get(0).getType());
        assertEquals("CRITIQUE", hub.history().get(0).getSeverity());
    }

    @Test
    void classifiesHighRespiratoryRateAsRespiratoryDistressNotFall() {
        AlertHub hub = new AlertHub();

        hub.ingest(vitals(82).toBuilder().setRespiratoryRate(30).build());

        assertEquals("FREQUENCE_RESPIRATOIRE_ELEVEE", hub.history().get(0).getType());
    }

    @Test
    void createsNews2AlertFromAnAggregateScore() {
        AlertHub hub = new AlertHub();
        VitalSign sample = vitals(111).toBuilder()
                .setSpo2(93)
                .setRespiratoryRate(24)
                .setSupplementalOxygen(false)
                .setAlteredMentalStatus(false)
                .build();

        hub.ingest(sample);

        assertEquals("ALERTE_NEWS2", hub.history().get(0).getType());
        assertEquals(6, hub.history().get(0).getNews2Score());
        assertEquals(true, hub.history().get(0).getNews2Complete());
    }

    private VitalSign vitals(int heartRate) {
        return VitalSign.newBuilder()
                .setIns("90000001")
                .setDeviceId("TEST-HOLTER")
                .setTimestampMs(System.currentTimeMillis())
                .setHeartRate(heartRate)
                .setSpo2(98)
                .setSystolic(120)
                .setDiastolic(80)
                .setTemperature(36.5)
                .setRespiratoryRate(16)
                .build();
    }
}
