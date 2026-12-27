package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.CommandObservation.Failure;
import ovh.fahrenheit.commandkit.core.CommandObservation.Stage;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandObservationTest {

    private final List<CommandObservation> events = new ArrayList<>();

    private final CommandSubmission<String> request = new CommandSubmission<>(new Greet("private"), "external");

    private final CommandObserver broken = event -> {
        throw new IllegalStateException("Observer failed");
    };

    @Test
    void failedObserverCannotChangeTheResultOrPreventLaterNotifications() {
        // Arrange
        var bus = CommandBus.builder().register(Greet.class, command -> "secret result").build();
        var gateway = new CommandGateway(bus).withObservers(broken, events::add);

        // Act
        var execution = gateway.execute(request);

        // Assert
        assertThat(execution.result()).isEqualTo("secret result");
        assertThat(events).extracting(CommandObservation::stage)
                .containsExactly(Stage.SUBMITTED, Stage.DISPATCHING, Stage.RETURNED);
        assertThat(events).allSatisfy(event -> {
            assertThat(event.commandType()).isEqualTo(Greet.class);
            assertThat(event.attemptId()).isEqualTo(execution.receipt().commandId());
            assertThat(event.correlationId()).isEqualTo(events.getFirst().correlationId()).isNotNull();
            assertThat(event.failure()).isNull();
            assertThat(event.auditAttributes()).isEmpty();
        });
        assertThat(events.getLast().executionId()).isEqualTo(execution.receipt().commandId());
        assertThat(events.toString()).doesNotContain("private", "external", "secret result");
    }

    @Test
    void snapshotsOnlySelectedFieldsOnceBeforeDispatchAndOmitsThemFromLogs() {
        // Arrange
        var fields = new HashMap<String, String>();
        var calls = new AtomicInteger();
        var bus = CommandBus.builder().register(Greet.class, command -> {
            fields.clear();

            return "done";
        }).build();
        var gateway = new CommandGateway(bus).withObservers(List.of(events::add),
                CommandFailureClassifier.DEFAULT, command -> {
                    calls.incrementAndGet();
                    fields.put("initial", ((Greet) command).name().substring(0, 1));

                    return fields;
                });

        // Act
        gateway.execute(request);

        // Assert
        assertThat(calls).hasValue(1);
        assertThat(events.getFirst().auditAttributes()).isEmpty();
        assertThat(events.get(1).auditAttributes()).isEqualTo(Map.of("initial", "p"));
        assertThat(events.getLast().auditAttributes()).isEqualTo(Map.of("initial", "p"));
        assertThat(events.toString()).doesNotContain("private", "initial");

        // Act & Assert
        assertThatThrownBy(() -> events.getLast().auditAttributes().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void invalidOrFailedExtractionDiscardsAllFieldsWithoutChangingExecution() {
        // Arrange
        var bus = CommandBus.builder().register(Greet.class, Greet::name).build();
        var invalid = new HashMap<String, String>();
        invalid.put("partial", "sensitive");
        invalid.put("missing", null);
        var extractors = List.<CommandAuditExtractor>of(command -> null, command -> invalid, command -> {
            throw new IllegalStateException("private");
        });

        for (var extractor : extractors) {
            // Arrange
            var gateway = new CommandGateway(bus).withObservers(List.of(events::add),
                    CommandFailureClassifier.DEFAULT, extractor);

            // Act
            var result = gateway.execute(request);

            // Assert
            assertThat(result.result()).isEqualTo("private");
            assertThat(events).allSatisfy(event -> assertThat(event.auditAttributes()).isEmpty());
        }
    }

    @Test
    void denialPrecedesLookupAndSurvivesBrokenExtensions() {
        // Arrange
        var denied = new IllegalStateException("private reason");
        var gateway = new CommandGateway(CommandBus.builder().build(), command -> {
            throw denied;
        }).withObservers(List.of(broken, events::add), (cause, fallback) -> {
            throw new IllegalArgumentException();
        }, command -> {
            throw new AssertionError("Denied commands must never reach the extractor");
        });

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(request)).isSameAs(denied);
        assertThat(events).extracting(CommandObservation::stage).containsExactly(Stage.SUBMITTED, Stage.FAILED);
        assertThat(events.getLast().failure()).isEqualTo(Failure.AUTHORIZATION);
        assertThat(events.getLast().auditAttributes()).isEmpty();
        assertThat(events.toString()).doesNotContain("private reason");
    }

    @Test
    void missingHandlerAndValidationHaveDistinctCategories() {
        // Arrange
        var missing = new CommandGateway(CommandBus.builder().build()).withObservers(events::add);
        var invalid = new CommandValidationException("Invalid input");
        var bus = CommandBus.builder().register(Greet.class, Greet::name)
                .validator(Greet.class, command -> {
                    throw invalid;
                }).build();
        var validating = new CommandGateway(bus).withObservers(events::add);

        // Act & Assert
        assertThatThrownBy(() -> missing.execute(request)).isInstanceOf(CommandHandlerNotFoundException.class);
        assertThat(events.getLast().failure()).isEqualTo(Failure.MISSING_HANDLER);

        // Arrange
        events.clear();

        // Act & Assert
        assertThatThrownBy(() -> validating.execute(request)).isSameAs(invalid);
        assertThat(events).extracting(CommandObservation::stage)
                .containsExactly(Stage.SUBMITTED, Stage.DISPATCHING, Stage.FAILED);
        assertThat(events.getLast().failure()).isEqualTo(Failure.VALIDATION);
    }

    @Test
    void storeFailureAfterDispatchDoesNotSignalReturn() {
        // Arrange
        var failure = new IllegalStateException("Write failed");
        var store = new CommandExecutionStore() {
            @Override
            public <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt receipt,
                                                    Supplier<R> handler) {
                handler.get();

                throw failure;
            }
        };
        var bus = CommandBus.builder().register(Greet.class, Greet::name).build();
        var gateway = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL, store, Clock.systemUTC())
                .withObservers(events::add);
        var key = new IdempotencyKey(UUID.randomUUID());
        var keyed = new CommandSubmission<>(request.command(), request.type(), key,
                CommandFingerprinter.SHA256.fingerprint("private"));

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(keyed)).isSameAs(failure);
        assertThat(events).extracting(CommandObservation::stage)
                .containsExactly(Stage.SUBMITTED, Stage.DISPATCHING, Stage.FAILED);
        assertThat(events.getLast().failure()).isEqualTo(Failure.INFRASTRUCTURE);
        assertThat(events.getLast().executionId()).isNull();
        assertThat(events.toString()).doesNotContain(key.value().toString());
    }

    record Greet(String name) implements Command<String> {
    }
}
