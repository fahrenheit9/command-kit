package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.CommandObservation.Failure;
import ovh.fahrenheit.commandkit.core.CommandObservation.Stage;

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
        var gateway = CommandGateway.builder(bus)
                .observer(broken)
                .observer(events::add)
                .build();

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
        var gateway = CommandGateway.builder(bus)
                .observer(events::add)
                .failureClassifier(CommandFailureClassifier.DEFAULT)
                .auditExtractor(command -> {
                    calls.incrementAndGet();
                    fields.put("initial", ((Greet) command).name().substring(0, 1));

                    return fields;
                })
                .build();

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
            var gateway = CommandGateway.builder(bus)
                    .observer(events::add)
                    .failureClassifier(CommandFailureClassifier.DEFAULT)
                    .auditExtractor(extractor)
                    .build();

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
        var gateway = CommandGateway.builder(CommandBus.builder().build())
                .authorizer(command -> {
                    throw denied;
                })
                .observer(broken)
                .observer(events::add)
                .failureClassifier((cause, fallback) -> {
                    throw new IllegalArgumentException();
                })
                .auditExtractor(command -> {
                    throw new AssertionError("Denied commands must never reach the extractor");
                })
                .build();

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
        var missing = CommandGateway.builder(CommandBus.builder().build())
                .observer(events::add)
                .build();
        var invalid = new CommandValidationException("Invalid input");
        var bus = CommandBus.builder().register(Greet.class, Greet::name)
                .validator(Greet.class, command -> {
                    throw invalid;
                }).build();
        var validating = CommandGateway.builder(bus)
                .observer(events::add)
                .build();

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
    void markerDoesNotTurnAnAuthorizationFailureIntoABusinessRejection() {
        // Arrange
        var denied = new Rejected();
        var gateway = CommandGateway.builder(CommandBus.builder().build())
                .authorizer(command -> {
                    throw denied;
                })
                .observer(events::add)
                .build();

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(request)).isSameAs(denied);
        assertThat(events).extracting(CommandObservation::stage).containsExactly(Stage.SUBMITTED, Stage.FAILED);
        assertThat(events.getLast().failure()).isEqualTo(Failure.AUTHORIZATION);
    }

    @Test
    void markedValidationFailureDefaultsToBusinessEvenWhenTheClassifierFails() {
        // Arrange
        var rejection = new Rejected();
        var bus = CommandBus.builder().register(Greet.class, command -> {
            throw rejection;
        }).build();
        var builder = CommandGateway.builder(bus).observer(events::add);
        var gateways = List.of(builder.build(),
                builder.failureClassifier((cause, fallback) -> null).build(),
                builder.failureClassifier((cause, fallback) -> {
                    throw new IllegalStateException("Classifier unavailable");
                }).build());

        for (var gateway : gateways) {
            // Arrange
            events.clear();

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(request)).isSameAs(rejection);
            assertThat(events).extracting(CommandObservation::stage)
                    .containsExactly(Stage.SUBMITTED, Stage.DISPATCHING, Stage.FAILED);
            assertThat(events.getLast().failure()).isEqualTo(Failure.BUSINESS);
        }
    }

    @Test
    void hostCanOverrideTheMarkerWithoutReplacingTheException() {
        // Arrange
        var rejection = new Rejected();
        var bus = CommandBus.builder().register(Greet.class, command -> {
            throw rejection;
        }).build();
        var gateway = CommandGateway.builder(bus)
                .observer(events::add)
                .failureClassifier((cause, fallback) -> {
                    assertThat(cause).isSameAs(rejection);
                    assertThat(fallback).isEqualTo(Failure.BUSINESS);

                    return Failure.VALIDATION;
                }).build();

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(request)).isSameAs(rejection);
        assertThat(events.getLast().failure()).isEqualTo(Failure.VALIDATION);
    }

    @Test
    void storeFailureAfterDispatchDoesNotSignalReturn() {
        // Arrange
        var failure = new IllegalStateException("Write failed", new Rejected());
        var store = new CommandExecutionStore() {
            @Override
            public <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt receipt,
                                                    Supplier<R> handler) {
                handler.get();

                throw failure;
            }
        };
        var bus = CommandBus.builder().register(Greet.class, Greet::name).build();
        var gateway = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(store)
                .observer(events::add)
                .build();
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

    static final class Rejected extends CommandValidationException implements BusinessFailure {

        Rejected() {
            super("Private rejection");
        }
    }

    record Greet(String name) implements Command<String> {
    }
}
