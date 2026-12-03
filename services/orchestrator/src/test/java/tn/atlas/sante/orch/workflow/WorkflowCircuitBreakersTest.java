package tn.atlas.sante.orch.workflow;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowCircuitBreakersTest {

    @Test
    void opensAfterRepeatedFailuresAndRejectsCallsUntilRecoveryWindow() {
        WorkflowCircuitBreakers breakers = new WorkflowCircuitBreakers();
        AtomicInteger calls = new AtomicInteger();

        for (int attempt = 0; attempt < 3; attempt++) {
            assertThatThrownBy(() -> breakers.execute("soap", () -> {
                calls.incrementAndGet();
                throw new IllegalStateException("dependency failure");
            })).isInstanceOf(IllegalStateException.class);
        }

        assertThatThrownBy(() -> breakers.execute("soap", calls::incrementAndGet))
                .isInstanceOf(WorkflowCircuitBreakers.CircuitOpenException.class);
        assertThat(calls).hasValue(3);

        assertThat(breakers.execute("graphql", calls::incrementAndGet)).isEqualTo(4);
    }
}
