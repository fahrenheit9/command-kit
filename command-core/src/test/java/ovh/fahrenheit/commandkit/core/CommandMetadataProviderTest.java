package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandMetadataProviderTest {

    @Test
    void rootsReadFreshHostStateAndChildrenInheritTheSnapshot() {
        // Arrange
        var calls = new AtomicInteger();
        var attributes = new HashMap<>(Map.of("user", "alice"));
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
        attributes.put("user", "bob");
        var second = gateway.execute(new CommandSubmission<>(new Inspect(), "inspect")).result();

        // Assert
        assertThat(calls).hasValue(2);
        assertThat(first.attributes()).containsEntry("user", "alice");
        assertThat(second.attributes()).containsEntry("user", "bob");
        assertThat(CommandContext.currentMetadata()).isEmpty();
    }

    @Test
    void explicitMetadataIsPreservedAndCollisionsFailWithoutLeakingValues() {
        // Arrange
        var explicit = new CommandMetadata(null, Map.of("user", "alice"));
        var attributes = new HashMap<>(Map.of("pod", "west"));
        var bus = CommandBus.builder().metadataProvider(() -> attributes)
                .register(Inspect.class, command -> CommandContext.currentMetadata().orElseThrow()).build();

        // Act
        var result = CommandContext.withMetadata(explicit, () -> bus.dispatch(new Inspect()));

        // Assert
        assertThat(result.correlationId()).isEqualTo(explicit.correlationId());
        assertThat(result.attributes()).containsExactlyInAnyOrderEntriesOf(Map.of("user", "alice", "pod", "west"));
        assertThat(explicit.attributes()).containsOnlyKeys("user");

        // Arrange
        attributes.put("user", "bob");

        // Act & Assert
        assertThatThrownBy(() -> CommandContext.withMetadata(explicit, () -> bus.dispatch(new Inspect())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("alice").hasMessageNotContaining("bob");

        // Assert
        assertThat(CommandContext.currentMetadata()).isEmpty();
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
        var gateway = new CommandGateway(CommandBus.builder().build(), CommandAuthorizer.PERMIT_ALL,
                store, Clock.systemUTC(),
                IdempotencyPolicy.REQUIRED, () -> {
                    events.add("scope");
                    return IdempotencyScope.of("workspace");
                }, () -> {
                    throw new IllegalStateException("Host unavailable");
                });
        var submission = new CommandSubmission<>(new Inspect(), "inspect", new IdempotencyKey(UUID.randomUUID()),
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
