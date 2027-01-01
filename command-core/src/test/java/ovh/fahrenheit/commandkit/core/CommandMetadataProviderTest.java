package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandMetadataProviderTest {

    private static final String INSPECT_NAME = "inspect";

    private static final String USER = "user";

    private static final String ALICE = "alice";

    private static final String BOB = "bob";

    private static final String POD = "pod";

    private static final String WEST = "west";

    @Test
    void rootsReadFreshHostStateAndChildrenInheritTheSnapshot() {
        // Arrange
        var calls = new AtomicInteger();
        var attributes = new HashMap<>(Map.of(USER, ALICE));
        var child = CommandBus.builder().metadataProvider(() -> {
            throw new AssertionError("Nested commands must inherit metadata");
        }).register(Inspect.class, command -> CommandContext.currentMetadata().orElseThrow()).build();
        var bus = CommandBus.builder().metadataProvider(() -> {
            calls.incrementAndGet();
            return attributes;
        }).register(Inspect.class, command -> child.dispatch(command)).build();
        var gateway = new CommandGateway(bus);

        // Act
        var first = bus.dispatch(new Inspect());
        attributes.put(USER, BOB);
        var second = gateway.execute(new CommandSubmission<>(new Inspect(), INSPECT_NAME)).result();

        // Assert
        assertThat(calls).hasValue(2);
        assertThat(first.attributes()).containsEntry(USER, ALICE);
        assertThat(second.attributes()).containsEntry(USER, BOB);
        assertThat(CommandContext.currentMetadata()).isEmpty();
    }

    @Test
    void explicitMetadataIsPreservedAcrossSuccessfulAndFailedOperations() throws Exception {
        // Arrange
        var explicit = new CommandMetadata(null, Map.of(USER, ALICE));
        var attributes = new HashMap<>(Map.of(POD, WEST));
        var bus = CommandBus.builder().metadataProvider(() -> attributes)
                .register(Inspect.class, command -> CommandContext.currentMetadata().orElseThrow()).build();

        // Act
        var result = CommandContext.withMetadata(explicit, () -> bus.dispatch(new Inspect()));

        // Assert
        assertThat(result.correlationId()).isEqualTo(explicit.correlationId());
        assertThat(result.attributes()).containsExactlyInAnyOrderEntriesOf(Map.of(USER, ALICE, POD, WEST));
        assertThat(explicit.attributes()).containsOnlyKeys(USER);

        // Arrange
        attributes.put(USER, BOB);

        try (var worker = Executors.newSingleThreadExecutor()) {
            // Act & Assert
            worker.submit(() -> {
                assertThatThrownBy(() -> CommandContext.withMetadata(explicit, () -> bus.dispatch(new Inspect())))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageNotContaining(USER)
                        .hasMessageNotContaining(ALICE)
                        .hasMessageNotContaining(BOB);
            }).get();

            // Act
            var next = worker.submit(() -> {
                // Assert
                assertThat(CommandContext.current()).isEmpty();
                assertThat(CommandContext.currentMetadata()).isEmpty();

                // Act
                return bus.dispatch(new Inspect());
            }).get();

            // Assert
            assertThat(next.correlationId()).isNotEqualTo(explicit.correlationId());
            assertThat(next.attributes()).isEqualTo(attributes);
        }
    }

    @Test
    void providerFailureStopsScopeResolutionAndStoreAccess() {
        // Arrange
        var events = new ArrayList<String>();
        var store = new ScopedCommandExecutionStore() {
            @Override
            public <R> CommandExecution<R> executeScoped(IdempotencyScope scope, CommandSubmission<R> submission,
                                                         CommandReceipt candidate, Supplier<R> handler) {
                events.add("store");
                return new CommandExecution<>(candidate, handler.get());
            }
        };
        var gateway = CommandGateway.builder(CommandBus.builder().build())
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(store)
                .clock(Clock.systemUTC())
                .idempotencyPolicy(IdempotencyPolicy.REQUIRED)
                .scopeResolver(() -> {
                    events.add("scope");
                    return IdempotencyScope.of("workspace");
                })
                .metadataProvider(() -> {
                    throw new IllegalStateException("Host unavailable");
                })
                .build();
        var submission = new CommandSubmission<>(new Inspect(), INSPECT_NAME, new IdempotencyKey(UUID.randomUUID()),
                CommandFingerprinter.SHA256.fingerprint("{}"));

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(submission)).hasMessage("Host unavailable");

        // Assert
        assertThat(events).isEmpty();
        assertThat(CommandContext.currentMetadata()).isEmpty();
    }

    @Test
    void rejectsAnotherProviderOnTheSameBuilder() {
        // Arrange
        var builder = CommandBus.builder().metadataProvider(Map::of);

        // Act & Assert
        assertThatThrownBy(() -> builder.metadataProvider(Map::of)).isInstanceOf(IllegalStateException.class);
    }

    record Inspect() implements Command<CommandMetadata> {
    }
}
