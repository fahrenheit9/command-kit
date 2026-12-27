package ovh.fahrenheit.commandkit.spring;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import jakarta.validation.ConstraintViolationException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandChain;
import ovh.fahrenheit.commandkit.core.CommandId;
import ovh.fahrenheit.commandkit.core.CommandInterceptor;
import ovh.fahrenheit.commandkit.core.CommandObservation;
import ovh.fahrenheit.commandkit.core.CommandObserver;
import ovh.fahrenheit.commandkit.core.CommandValidationException;

import java.util.Locale;
import java.util.Objects;

/**
 * Observes gateway submissions and bus executions at separate boundaries.
 * Register the same instance as a gateway observer and a bus interceptor.
 * Only fixed operation names and bounded outcomes are exported.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class CommandTelemetry implements CommandObserver, CommandInterceptor, ValidationInstrumentation {

    private final ObservationRegistry registry;

    private final ThreadLocal<Submission> current = new ThreadLocal<>();

    public CommandTelemetry(ObservationRegistry registry) {
        this.registry = Objects.requireNonNull(registry);
    }

    @Override
    public void observe(CommandObservation event) {
        switch (event.stage()) {
            case SUBMITTED -> {
                var active = start("commandkit.submission");
                if (active != null) {
                    current.set(new Submission(event.attemptId(), active, current.get()));
                }
            }
            case DISPATCHING -> {
                // Only the interceptor measures actual bus executions.
            }
            case RETURNED -> finish(event, "success");
            case REPLAYED -> finish(event, "replay");
            case FAILED -> finish(event, event.failure().name().toLowerCase(Locale.ROOT));
        }
    }

    @Override
    public <R> R intercept(Command<R> command, CommandChain<R> chain) {
        return measure("commandkit.execution", chain);
    }

    @Override
    public void observeValidation(Runnable check) {
        measure("commandkit.validation", () -> {
            check.run();

            return null;
        });
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private <R> R measure(String name, CommandChain<R> chain) {
        var active = start(name);
        if (active == null) {
            return chain.proceed();
        }

        var outcome = "success";
        try {
            return chain.proceed();
        } catch (CommandValidationException | ConstraintViolationException failure) {
            outcome = "validation";
            throw failure;
        } catch (RuntimeException | Error failure) {
            outcome = "failure";
            throw failure;
        } finally {
            stop(active, outcome);
        }
    }

    private Active start(String name) {
        try {
            var observation = Observation.start(name, registry);

            return new Active(observation, observation.openScope());
        } catch (RuntimeException ignored) {
            // A failing instrumentation handler must not prevent dispatch.
            return null;
        }
    }

    private void finish(CommandObservation event, String outcome) {
        var submission = current.get();
        if (submission == null || !submission.id().equals(event.attemptId())) {
            return;
        }

        if (submission.parent() == null) {
            current.remove();
        } else {
            current.set(submission.parent());
        }

        stop(submission.active(), outcome);
    }

    private void stop(Active active, String outcome) {
        var observation = active.observation();
        try {
            try {
                active.scope().close();
                observation.lowCardinalityKeyValue("outcome", outcome);
                if (!outcome.equals("success") && !outcome.equals("replay")) {
                    observation.error(new CommandFailure(outcome));
                }
            } finally {
                observation.stop();
            }
        } catch (RuntimeException ignored) {
            // Preserve the business result or the original exception if an exporter fails.
        }
    }

    private record Active(Observation observation, Observation.Scope scope) {
    }

    private record Submission(CommandId id, Active active, Submission parent) {
    }

    // Tracing handlers can export exception messages, causes and stack traces.
    private static final class CommandFailure extends RuntimeException {

        private CommandFailure(String outcome) {
            super(outcome, null, false, false);
        }
    }
}
