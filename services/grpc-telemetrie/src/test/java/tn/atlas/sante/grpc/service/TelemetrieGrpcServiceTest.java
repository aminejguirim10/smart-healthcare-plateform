package tn.atlas.sante.grpc.service;

import io.grpc.stub.StreamObserver;
import tn.atlas.sante.grpc.engine.AlertHub;
import tn.atlas.sante.grpc.gen.MedicalAlert;
import tn.atlas.sante.grpc.gen.SubscribeRequest;
import tn.atlas.sante.grpc.gen.VitalSign;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TelemetrieGrpcServiceTest {

    @Test
    void replaysAlertsRaisedBeforeASubscriberConnected() {
        AlertHub hub = new AlertHub();
        hub.ingest(VitalSign.newBuilder()
                .setIns("90000001")
                .setDeviceId("TEST-HOLTER")
                .setHeartRate(142)
                .setSpo2(98)
                .setSystolic(120)
                .setRespiratoryRate(16)
                .build());
        RecordingObserver<MedicalAlert> observer = new RecordingObserver<>();

        new TelemetrieGrpcService(hub).subscribeAlerts(
                SubscribeRequest.newBuilder().setIns("90000001").build(), observer);

        assertEquals(1, observer.values.size());
        assertEquals("CRISE_CARDIAQUE", observer.values.get(0).getType());
    }

    private static final class RecordingObserver<T> implements StreamObserver<T> {
        private final List<T> values = new ArrayList<>();

        @Override
        public void onNext(T value) {
            values.add(value);
        }

        @Override
        public void onError(Throwable error) {}

        @Override
        public void onCompleted() {}
    }
}
