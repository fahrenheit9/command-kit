package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandContextTest {

    @Test
    void recursiveGatewayCallsKeepImmediateParentsAndRestoreEachFrame() {
        // Arrange
        var gateway = new AtomicReference<CommandGateway>();
        var attempts = new ArrayList<CommandContext>();
        var bus = CommandBus.builder().register(Inspect.class, command -> {
            var frame = current();
            attempts.add(frame);
            if (attempts.size() < 3) {
                var child = gateway.get().execute(new CommandSubmission<>(command, "inspect"));

                assertThat(child.receipt().idempotencyKey()).isNull();
                assertThat(child.result().causationId()).isEqualTo(frame.commandId());
                assertThat(current()).isSameAs(frame);
            }

            return frame;
        }).build();
        gateway.set(new CommandGateway(bus));

        // Act
        var root = gateway.get().execute(new CommandSubmission<>(new Inspect(), "inspect"));

        // Assert
        assertThat(attempts).hasSize(3);
        assertThat(attempts).extracting(CommandContext::commandId).doesNotHaveDuplicates();
        assertThat(attempts).extracting(CommandContext::correlationId)
                .containsOnly(root.result().correlationId());
        assertEmptyContext();
    }

    @Test
    void redispatchingTheSameInstanceFromAHandlerStartsAChild() {
        // Arrange
        var bus = new AtomicReference<CommandBus>();
        var attempts = new ArrayList<CommandContext>();
        bus.set(CommandBus.builder().register(Inspect.class, command -> {
            attempts.add(current());
            if (attempts.size() == 1) {
                return bus.get().dispatch(command);
            }

            return current();
        }).build());
        var gateway = new CommandGateway(bus.get());

        // Act
        var execution = gateway.execute(new CommandSubmission<>(new Inspect(), "inspect"));

        // Assert
        var parent = attempts.getFirst();
        assertThat(execution.receipt().commandId()).isEqualTo(parent.commandId());
        assertThat(execution.result().causationId()).isEqualTo(parent.commandId());
        assertThat(execution.result().commandId()).isNotEqualTo(parent.commandId());
        assertEmptyContext();
    }

    @Test
    void directDispatchSharesOneAttemptAcrossPipelineLayers() {
        // Arrange
        var seen = new ArrayList<CommandContext>();
        var bus = CommandBus.builder()
                .interceptor(new CommandInterceptor() {
                    @Override
                    public <R> R intercept(Command<R> command, CommandChain<R> chain) {
                        seen.add(current());
                        return chain.proceed();
                    }
                })
                .validator(Inspect.class, command -> seen.add(current()))
                .register(Inspect.class, command -> current())
                .build();
        var outer = new CommandPipeline(bus, List.of(), List.of());

        // Act
        var first = outer.dispatch(new Inspect());
        var second = outer.dispatch(new Inspect());

        // Assert
        assertThat(seen).containsExactly(first, first, second, second);
        assertThat(first.commandId()).isNotEqualTo(second.commandId());
        assertThat(first.correlationId()).isNotEqualTo(second.correlationId());
        assertThat(first.causationId()).isNull();
        assertThat(first.metadata().attributes()).isEmpty();
        assertEmptyContext();
    }

    @Test
    void nestedDirectAndGatewayCallsUseTheImmediateParentAndRestoreItAfterFailure() {
        // Arrange
        var metadata = new CommandMetadata(UUID.randomUUID(), Map.of("region", "west"));
        var seen = new ArrayList<CommandContext>();
        var leaf = new CommandGateway(CommandBus.builder()
                .register(Inspect.class, command -> current())
                .build());
        var child = CommandBus.builder().registerVoid(Child.class, command -> {
            var parent = current();
            seen.add(parent);

            var result = leaf.execute(new CommandSubmission<>(new Inspect(), "inspect"));

            assertThat(result.receipt().commandId()).isEqualTo(result.result().commandId());
            assertThat(result.receipt().idempotencyKey()).isNull();
            seen.add(result.result());
            assertThat(current()).isSameAs(parent);
            throw new IllegalStateException("Child failed");
        }).build();
        var root = CommandBus.builder().register(Inspect.class, command -> {
            var parent = current();
            seen.add(parent);

            assertThatThrownBy(() -> child.dispatch(new Child())).hasMessage("Child failed");
            assertThat(current()).isSameAs(parent);
            return parent;
        }).build();

        // Act
        var result = CommandContext.withMetadata(metadata, () -> new CommandGateway(root)
                .execute(new CommandSubmission<>(new Inspect(), "root")));

        // Assert
        assertThat(result.receipt().commandId()).isEqualTo(seen.getFirst().commandId());
        assertThat(seen).extracting(CommandContext::commandId).doesNotHaveDuplicates();
        assertThat(seen).extracting(CommandContext::causationId)
                .containsExactly(null, seen.get(0).commandId(), seen.get(1).commandId());
        assertThat(seen).allSatisfy(context -> assertThat(context.metadata()).isSameAs(metadata));
        assertEmptyContext();
    }

    @Test
    void replayUsesFreshAttemptMetadataAndTheOriginalReceipt() {
        // Arrange
        var key = new IdempotencyKey(UUID.randomUUID());
        var original = new CommandReceipt(CommandId.random(), key, "inspect", Instant.EPOCH);
        var attempts = new ArrayList<CommandContext>();
        var store = new CommandExecutionStore() {
            @Override
            public <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt candidate,
                                                    Supplier<R> handler) {
                attempts.add(current());
                assertThat(current().commandId()).isEqualTo(candidate.commandId());
                return new CommandExecution<>(original, null, true);
            }
        };
        var gateway = CommandGateway.builder(CommandBus.builder().build())
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(store)
                .clock(Clock.systemUTC())
                .build();
        var submission = new CommandSubmission<>(new Inspect(), "inspect", key,
                CommandFingerprinter.SHA256.fingerprint("{}"));

        // Act
        var first = gateway.execute(submission);
        var second = gateway.execute(submission);

        // Assert
        assertThat(first.replayed()).isTrue();
        assertThat(first.receipt()).isSameAs(original);
        assertThat(second.receipt()).isSameAs(original);
        assertThat(attempts).extracting(CommandContext::commandId)
                .doesNotContain(original.commandId()).doesNotHaveDuplicates();
        assertThat(attempts).extracting(CommandContext::correlationId).doesNotHaveDuplicates();
        assertEmptyContext();
    }

    @Test
    void keyedExecutionSharesTheStoreContextWithTheHandlerAndCleansUpOnStoreFailure() {
        // Arrange
        var store = new CommandExecutionStore() {
            @Override
            public <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt candidate,
                                                    Supplier<R> handler) {
                var attempt = current();
                assertThat(attempt.commandId()).isEqualTo(candidate.commandId());
                assertThat(handler.get()).isSameAs(attempt);
                assertThat(current()).isSameAs(attempt);
                throw new IllegalStateException("Store failed");
            }
        };
        var bus = CommandBus.builder().register(Inspect.class, command -> current()).build();
        var gateway = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(store)
                .clock(Clock.systemUTC())
                .build();
        var submission = new CommandSubmission<>(new Inspect(), "inspect", new IdempotencyKey(UUID.randomUUID()),
                CommandFingerprinter.SHA256.fingerprint("{}"));

        // Act & Assert
        assertThatThrownBy(() -> CommandContext.withMetadata(new CommandMetadata(), () -> gateway.execute(submission)))
                .hasMessage("Store failed");

        // Assert
        assertEmptyContext();
    }

    @Test
    void hostAttributesAreImmutableRedactedAndCannotBeReplaced() {
        // Arrange
        var attributes = new HashMap<>(Map.of("workspace", "private"));

        // Act
        var metadata = new CommandMetadata(null, attributes);
        attributes.clear();

        CommandContext.withMetadata(metadata, () -> {
            // Assert
            assertThat(CommandContext.current()).isEmpty();
            assertThat(CommandContext.currentMetadata()).contains(metadata);

            // Act & Assert
            assertThatThrownBy(() -> CommandContext.withMetadata(new CommandMetadata(), () -> null))
                    .isInstanceOf(IllegalStateException.class);
            return null;
        });

        // Assert
        assertThat(metadata.attributes()).containsEntry("workspace", "private");

        // Act & Assert
        assertThatThrownBy(() -> metadata.attributes().clear()).isInstanceOf(UnsupportedOperationException.class);

        // Assert
        assertThat(metadata.toString()).doesNotContain("workspace", "private");
        assertEmptyContext();
    }

    @Test
    void invalidMetadataIsRejectedWithoutEchoingTheInput() {
        // Act & Assert
        assertThatThrownBy(() -> new CommandMetadata(null, Map.of(" ", "value")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CommandMetadata(null, Map.of("name", "user\n")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CommandMetadata(null, Map.of("hint", "private\rvalue")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("private");

        // Assert
        assertEmptyContext();
    }

    @Test
    void failureRestoresTheOperationAndDoesNotLeakIntoTheNextRoot() {
        // Arrange
        var metadata = new CommandMetadata(null, Map.of("region", "west"));
        var bus = CommandBus.builder().register(Inspect.class, command -> current()).build();

        CommandContext.withMetadata(metadata, () -> {
            // Act & Assert
            assertThatThrownBy(() -> bus.dispatch(new Child()))
                    .isInstanceOf(CommandHandlerNotFoundException.class);

            // Assert
            assertThat(CommandContext.current()).isEmpty();
            assertThat(CommandContext.currentMetadata()).contains(metadata);

            // Act
            var sibling = bus.dispatch(new Inspect());

            // Assert
            assertThat(sibling.causationId()).isNull();
            assertThat(sibling.metadata()).isSameAs(metadata);
            return null;
        });

        // Assert
        assertEmptyContext();

        // Act & Assert
        assertThat(bus.dispatch(new Inspect()).metadata().attributes()).isEmpty();
    }

    @Test
    void simultaneousCallsAndReusedWorkersRemainIsolated() throws Exception {
        // Arrange
        var started = new CountDownLatch(2);
        var bus = CommandBus.builder().register(Inspect.class, command -> {
            started.countDown();
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError(exception);
            }

            return current();
        }).build();

        try (var pool = Executors.newFixedThreadPool(2)) {
            // Act
            var futures = List.of("one", "two").stream().map(region -> pool.submit(() -> {
                var metadata = new CommandMetadata(null, Map.of("region", region));
                var context = CommandContext.withMetadata(metadata, () -> bus.dispatch(new Inspect()));

                // Assert
                assertThat(context.metadata()).isSameAs(metadata);
                assertEmptyContext();
                return bus.dispatch(new Inspect());
            })).toList();

            // Assert
            for (var future : futures) {
                var next = future.get(10, TimeUnit.SECONDS);
                assertThat(next.metadata().attributes()).isEmpty();
                assertThat(next.causationId()).isNull();
            }
        }
    }

    record Inspect() implements Command<CommandContext> {
    }

    record Child() implements Command<Void> {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static CommandContext current() {
        return CommandContext.current().orElseThrow();
    }

    private static void assertEmptyContext() {
        assertThat(CommandContext.current()).isEmpty();
        assertThat(CommandContext.currentMetadata()).isEmpty();
    }
}
