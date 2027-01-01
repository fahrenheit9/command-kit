package ovh.fahrenheit.commandkit.example;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandContext;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandMetadata;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicy;
import ovh.fahrenheit.commandkit.core.IdempotencyScope;
import ovh.fahrenheit.commandkit.example.infrastructure.InMemoryExecutionStore;
import ovh.fahrenheit.commandkit.example.user.UserId;
import ovh.fahrenheit.commandkit.example.user.command.CreateUserCommand;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryExecutionStoreTest {

    private final CommandSubmission<UserId> submission = new CommandSubmission<>(
            new CreateUserCommand("Ada"), "CreateUser", new IdempotencyKey(UUID.randomUUID()),
                    CommandFingerprinter.SHA256.fingerprint("{\"name\":\"Ada\"}"));

    @Test
    void rejectsReentrantKeyAndReleasesReservationAfterFailure() {
        // Arrange
        var calls = new AtomicInteger();
        var gateway = new AtomicReference<CommandGateway>();
        var bus = CommandBus.builder().register(CreateUserCommand.class, command -> {
            if (calls.incrementAndGet() == 1) {
                return gateway.get().execute(submission).result();
            }

            return new UserId(UUID.randomUUID());
        }).build();
        gateway.set(CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(new InMemoryExecutionStore())
                .clock(Clock.systemUTC())
                .idempotencyPolicy(IdempotencyPolicy.REQUIRED)
                .scopeResolver(() -> IdempotencyScope.of("workspace"))
                .build());

        // Act & Assert
        assertThatThrownBy(() -> gateway.get().execute(submission))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("already in progress");

        // Assert
        assertThat(calls).hasValue(1);

        // Act
        var retry = gateway.get().execute(submission);
        var replay = gateway.get().execute(submission);

        // Assert
        assertThat(retry.replayed()).isFalse();
        assertThat(replay).isEqualTo(retry.asReplay());
        assertThat(calls).hasValue(2);
    }

    @Test
    void concurrentSubmissionsExecuteOnlyOnce() throws Exception {
        // Arrange
        var calls = new AtomicInteger();
        var bus = CommandBus.builder().register(CreateUserCommand.class, command -> {
            calls.incrementAndGet();

            return new UserId(UUID.randomUUID());
        }).build();

        var gateway = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(new InMemoryExecutionStore())
                .clock(Clock.systemUTC())
                .build();
        var start = new CyclicBarrier(2);

        try (var pool = Executors.newFixedThreadPool(2)) {
            // Act
            var first = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);

                return gateway.execute(submission);
            });
            var second = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);

                return gateway.execute(submission);
            });

            var left = first.get(5, TimeUnit.SECONDS);
            var right = second.get(5, TimeUnit.SECONDS);

            // Assert
            assertThat(left.receipt()).isEqualTo(right.receipt());
            assertThat(left.result()).isEqualTo(right.result());
            assertThat(left.replayed()).isNotEqualTo(right.replayed());
            assertThat(calls).hasValue(1);
        }
    }

    @Test
    void concurrentRequestsReserveTheSameKeyOncePerTenant() throws Exception {
        // Arrange
        var calls = new AtomicInteger();
        var bus = CommandBus.builder().register(CreateUserCommand.class, command -> {
            calls.incrementAndGet();
            return new UserId(UUID.randomUUID());
        }).build();
        var gateway = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(new InMemoryExecutionStore())
                .clock(Clock.systemUTC())
                .idempotencyPolicy(IdempotencyPolicy.REQUIRED)
                .scopeResolver(() ->
                        IdempotencyScope.of(CommandContext.currentMetadata().orElseThrow().attributes().get("tenant")))
                .build();
        var start = new CyclicBarrier(4);

        try (var pool = Executors.newFixedThreadPool(4)) {
            // Act
            var futures = List.of("A", "B", "A", "B").stream().map(tenant -> pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                var metadata = new CommandMetadata(null, Map.of("tenant", tenant));

                return CommandContext.withMetadata(metadata, () -> gateway.execute(submission));
            })).toList();

            var first = futures.get(0).get(5, TimeUnit.SECONDS);
            var second = futures.get(1).get(5, TimeUnit.SECONDS);

            // Assert
            assertThat(first.result()).isNotEqualTo(second.result());
            assertThat(futures.get(2).get(5, TimeUnit.SECONDS).result()).isEqualTo(first.result());
            assertThat(futures.get(3).get(5, TimeUnit.SECONDS).result()).isEqualTo(second.result());
            assertThat(calls).hasValue(2);
        }
    }

    @Test
    void isolatesTenantAndPrincipalRetriesFromEachOtherAndFromGlobalEntries() {
        // Arrange
        var bus = CommandBus.builder().register(CreateUserCommand.class,
                command -> new UserId(UUID.randomUUID())).build();
        var store = new InMemoryExecutionStore();
        var global = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(store)
                .clock(Clock.systemUTC())
                .build();
        var scoped = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(store)
                .clock(Clock.systemUTC())
                .idempotencyPolicy(IdempotencyPolicy.OPTIONAL)
                .scopeResolver(() -> {
                    var attributes = CommandContext.currentMetadata().orElseThrow().attributes();

                    return IdempotencyScope.of(attributes.get("tenant"), attributes.get("user"));
                })
                .build();
        var alice = new CommandMetadata(null, Map.of("tenant", "A", "user", "alice"));
        var bob = new CommandMetadata(null, Map.of("tenant", "A", "user", "bob"));
        var otherTenant = new CommandMetadata(null, Map.of("tenant", "B", "user", "alice"));
        var changed = new CommandSubmission<>(new CreateUserCommand("Grace"), "CreateUser",
                submission.idempotencyKey(), CommandFingerprinter.SHA256.fingerprint("{\"name\":\"Grace\"}"));

        // Act
        var legacy = global.execute(submission);
        var first = CommandContext.withMetadata(alice, () -> scoped.execute(submission));
        var second = CommandContext.withMetadata(bob, () -> scoped.execute(submission));
        var third = CommandContext.withMetadata(otherTenant, () -> scoped.execute(submission));

        // Assert
        assertThat(first.result()).isNotIn(legacy.result(), second.result(), third.result());
        assertThat(first.receipt().commandId()).isNotIn(legacy.receipt().commandId(),
                second.receipt().commandId(), third.receipt().commandId());

        // Act & Assert
        assertThatThrownBy(() -> CommandContext.withMetadata(alice, () -> scoped.execute(changed)))
                .isInstanceOf(IdempotencyConflictException.class);

        // Arrange
        var retry = new CommandMetadata(null, Map.of("tenant", "A", "user", "alice", "client", "new"));

        // Act & Assert
        assertThat(CommandContext.withMetadata(retry, () -> scoped.execute(submission))).isEqualTo(first.asReplay());
        assertThat(CommandContext.withMetadata(bob, () -> scoped.execute(submission))).isEqualTo(second.asReplay());
        assertThat(global.execute(submission)).isEqualTo(legacy.asReplay());
    }

    @Test
    void handlerFailureLeavesTheKeyAvailableForRetry() {
        // Arrange
        var calls = new AtomicInteger();
        var bus = CommandBus.builder().register(CreateUserCommand.class, command -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("Transient failure");
            }

            return new UserId(UUID.randomUUID());
        }).build();

        var gateway = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(new InMemoryExecutionStore())
                .clock(Clock.systemUTC())
                .build();

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(submission)).isInstanceOf(IllegalStateException.class);

        // Act
        var accepted = gateway.execute(submission);
        var replay = gateway.execute(submission);

        // Assert
        assertThat(replay).isEqualTo(accepted.asReplay());
        assertThat(calls).hasValue(2);
    }
}
