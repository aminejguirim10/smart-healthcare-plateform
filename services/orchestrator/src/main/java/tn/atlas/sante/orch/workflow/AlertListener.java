package tn.atlas.sante.orch.workflow;

import io.grpc.stub.StreamObserver;
import tn.atlas.sante.grpc.gen.MedicalAlert;
import tn.atlas.sante.grpc.gen.SubscribeRequest;
import tn.atlas.sante.grpc.gen.TelemetrieServiceGrpc;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

@Component
@DependsOnDatabaseInitialization
public class AlertListener {

    private static final Logger log = LoggerFactory.getLogger(AlertListener.class);

    @GrpcClient("telemetrie")
    private TelemetrieServiceGrpc.TelemetrieServiceStub stub;

    private final PriseEnChargeService workflow;
    private final CopyOnWriteArrayList<Consumer<Map<String, Object>>> sse = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Map<String, Object>> journal = new CopyOnWriteArrayList<>();
    private final Set<String> processedAlertIds = ConcurrentHashMap.newKeySet();

    public AlertListener(PriseEnChargeService workflow, WorkflowExecutionStore executionStore) {
        this.workflow = workflow;
        this.journal.addAll(executionStore.recentResults());
    }

    @EventListener(ApplicationReadyEvent.class)
    public void listen() {
        Thread t = new Thread(this::attachLoop, "grpc-alert-listener");
        t.setDaemon(true);
        t.start();
    }

    private void attachLoop() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                attachBlocking();
            } catch (Exception e) {
                log.warn("Flux gRPC perdu, retry: {}", e.getMessage());
            }
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void attachBlocking() throws InterruptedException {
        Object lock = new Object();
        stub.subscribeAlerts(SubscribeRequest.newBuilder().setIns("").build(), new StreamObserver<>() {
            @Override
            public void onNext(MedicalAlert value) {
                if (!processedAlertIds.add(value.getId())) {
                    return;
                }
                log.info("Alerte gRPC {} / {}", value.getType(), value.getIns());
                MDC.put("correlationId", value.getId());
                try {
                    Map<String, Object> dossier = workflow.fromGrpcAlert(value);
                    journal.add(0, dossier);
                    sse.forEach(c -> c.accept(dossier));
                } catch (Exception e) {
                    processedAlertIds.remove(value.getId());
                    log.warn("Orchestration échouée: {}", e.getMessage());
                } finally {
                    MDC.remove("correlationId");
                }
            }

            @Override
            public void onError(Throwable t) {
                log.warn("Flux alertes interrompu: {}", t.getMessage());
                synchronized (lock) {
                    lock.notifyAll();
                }
            }

            @Override
            public void onCompleted() {
                synchronized (lock) {
                    lock.notifyAll();
                }
            }
        });
        synchronized (lock) {
            lock.wait();
        }
    }

    public void onEvent(Consumer<Map<String, Object>> consumer) {
        sse.add(consumer);
    }

    public void offEvent(Consumer<Map<String, Object>> consumer) {
        sse.remove(consumer);
    }

    public CopyOnWriteArrayList<Map<String, Object>> journal() {
        return journal;
    }
}
