package tn.atlas.sante.orch.workflow;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;

@Component
public class WorkflowCircuitBreakers {

    private static final int FAILURE_THRESHOLD = 3;
    private static final Duration OPEN_DURATION = Duration.ofSeconds(15);

    private final ConcurrentMap<String, Circuit> circuits = new ConcurrentHashMap<>();

    public <T> T execute(String dependency, Supplier<T> operation) {
        Circuit circuit = circuits.computeIfAbsent(dependency, ignored -> new Circuit());
        circuit.ensureClosed();
        try {
            T result = operation.get();
            circuit.recordSuccess();
            return result;
        } catch (RuntimeException exception) {
            circuit.recordFailure();
            throw exception;
        }
    }

    private static final class Circuit {
        private int consecutiveFailures;
        private Instant openUntil;

        private synchronized void ensureClosed() {
            if (openUntil == null) {
                return;
            }
            if (Instant.now().isBefore(openUntil)) {
                throw new CircuitOpenException();
            }
            openUntil = null;
            consecutiveFailures = 0;
        }

        private synchronized void recordSuccess() {
            consecutiveFailures = 0;
            openUntil = null;
        }

        private synchronized void recordFailure() {
            consecutiveFailures++;
            if (consecutiveFailures >= FAILURE_THRESHOLD) {
                openUntil = Instant.now().plus(OPEN_DURATION);
            }
        }
    }

    public static final class CircuitOpenException extends RuntimeException {
        public CircuitOpenException() {
            super("A downstream circuit is temporarily open");
        }
    }
}
