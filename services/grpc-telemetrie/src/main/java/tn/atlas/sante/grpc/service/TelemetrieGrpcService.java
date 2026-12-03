package tn.atlas.sante.grpc.service;

import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import tn.atlas.sante.grpc.engine.AlertHub;
import tn.atlas.sante.grpc.gen.Ack;
import tn.atlas.sante.grpc.gen.MedicalAlert;
import tn.atlas.sante.grpc.gen.PatientId;
import tn.atlas.sante.grpc.gen.SubscribeRequest;
import tn.atlas.sante.grpc.gen.TelemetrieServiceGrpc;
import tn.atlas.sante.grpc.gen.VitalSign;
import net.devh.boot.grpc.server.service.GrpcService;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

@GrpcService
public class TelemetrieGrpcService extends TelemetrieServiceGrpc.TelemetrieServiceImplBase {

    private final AlertHub hub;

    public TelemetrieGrpcService(AlertHub hub) {
        this.hub = hub;
    }

    @Override
    public StreamObserver<VitalSign> streamVitals(StreamObserver<Ack> responseObserver) {
        AtomicInteger count = new AtomicInteger();
        return new StreamObserver<>() {
            @Override
            public void onNext(VitalSign value) {
                hub.ingest(value);
                count.incrementAndGet();
            }

            @Override
            public void onError(Throwable t) {
                responseObserver.onError(t);
            }

            @Override
            public void onCompleted() {
                responseObserver.onNext(Ack.newBuilder().setStatus("OK").setReceived(count.get()).build());
                responseObserver.onCompleted();
            }
        };
    }

    @Override
    public void subscribeAlerts(SubscribeRequest request, StreamObserver<MedicalAlert> responseObserver) {
        Set<String> deliveredAlertIds = ConcurrentHashMap.newKeySet();
        Consumer<MedicalAlert> listener = alert -> {
            if ((request.getIns().isBlank() || request.getIns().equals(alert.getIns()))
                    && deliveredAlertIds.add(alert.getId())) {
                responseObserver.onNext(alert);
            }
        };
        hub.subscribe(listener);
        if (responseObserver instanceof ServerCallStreamObserver<?> serverObserver) {
            serverObserver.setOnCancelHandler(() -> hub.unsubscribe(listener));
            if (serverObserver.isCancelled()) {
                hub.unsubscribe(listener);
                return;
            }
        }
        hub.history().forEach(listener);
    }

    @Override
    public void latestVitals(PatientId request, StreamObserver<VitalSign> responseObserver) {
        VitalSign v = hub.latest(request.getIns());
        if (v == null) {
            responseObserver.onNext(VitalSign.newBuilder().setIns(request.getIns()).build());
        } else {
            responseObserver.onNext(v);
        }
        responseObserver.onCompleted();
    }
}
