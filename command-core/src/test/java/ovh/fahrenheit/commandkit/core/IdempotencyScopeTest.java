package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotencyScopeTest {

    private final CommandSubmission<String> keyed = new CommandSubmission<>(
            new Greet(), "greet", new IdempotencyKey(UUID.randomUUID()),
                    CommandFingerprinter.SHA256.fingerprint("{}"));

    private final CommandBus bus = CommandBus.builder().register(Greet.class, command -> "hello").build();

    private final RecordingStore store = new RecordingStore();

    @Test
    void hostMetadataAloneDoesNotChangeTheGlobalDefault() {
        // Arrange
        var gateway = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL, store, Clock.systemUTC());
        var metadata = new CommandMetadata(null, Map.of("workspace", "west"));

        // Act
        CommandContext.withMetadata(metadata, () -> gateway.execute(keyed));

        // Assert
        assertThat(store.scopes).containsExactly(IdempotencyScope.GLOBAL);
    }

    @Test
    void resolverFailurePropagatesBeforeLookupAndClearsContext() {
        // Arrange
        var failure = new IllegalStateException("Workspace unavailable");
        var gateway = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL,
                store, Clock.systemUTC(), IdempotencyPolicy.OPTIONAL, () -> {
            throw failure;
        });

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(keyed)).isSameAs(failure);

        // Assert
        assertThat(store.scopes).isEmpty();
        assertThat(CommandContext.current()).isEmpty();
    }

    @Test
    void missingOrInvalidScopeCannotFallBackToGlobalLookup() {
        // Arrange
        var resolvers = List.<IdempotencyScopeResolver>of(
                () -> null,
                () -> IdempotencyScope.GLOBAL,
                () -> IdempotencyScope.of("workspace", null));

        for (var resolver : resolvers) {
            var gateway = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL,
                    store, Clock.systemUTC(), IdempotencyPolicy.OPTIONAL, resolver);

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(keyed))
                    .isInstanceOf(IdempotencyPolicyException.class);

            // Assert
            assertThat(CommandContext.current()).isEmpty();
        }

        // Assert
        assertThat(store.scopes).isEmpty();
    }

    @Test
    void unkeyedCallsAndDisabledKeysSkipTheResolver() {
        // Arrange
        IdempotencyScopeResolver unexpected = () -> {
            throw new AssertionError("Unexpected scope lookup");
        };
        var optional = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL,
                store, Clock.systemUTC(), IdempotencyPolicy.OPTIONAL, unexpected);
        var disabled = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL,
                store, Clock.systemUTC(), IdempotencyPolicy.DISABLED, unexpected);

        // Act & Assert
        assertThat(optional.execute(new CommandSubmission<>(new Greet(), "greet")).result()).isEqualTo("hello");
        assertThatThrownBy(() -> disabled.execute(keyed)).isInstanceOf(IdempotencyPolicyException.class);

        // Assert
        assertThat(store.scopes).isEmpty();
    }

    @Test
    void resolvesOnceBeforeLookupWithoutChangingTheReceiptOrPayload() {
        // Arrange
        var metadata = new CommandMetadata(null, Map.of("workspace", "ignored"));
        var calls = new ArrayList<CommandId>();
        var gateway = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL,
                store, Clock.systemUTC(), IdempotencyPolicy.REQUIRED,
                () -> {
                    assertThat(store.scopes).isEmpty();
                    calls.add(CommandContext.current().orElseThrow().commandId());
                    return IdempotencyScope.of("workspace", "verified");
                });

        // Act
        var result = CommandContext.withMetadata(metadata, () -> gateway.execute(keyed));

        // Assert
        assertThat(result.receipt().idempotencyKey()).isEqualTo(keyed.idempotencyKey());
        assertThat(calls).containsExactly(result.receipt().commandId());
        assertThat(store.scopes).containsExactly(IdempotencyScope.of("workspace", "verified"));
        assertThat(store.submission).isSameAs(keyed);
    }

    @Test
    void scopesPreserveBoundariesAndRedactIdentity() {
        // Arrange
        var parts = new ArrayList<>(List.of("one:two", "three"));

        // Act
        var scope = new IdempotencyScope(parts);
        parts.clear();

        // Assert
        assertThat(scope).isEqualTo(IdempotencyScope.of("one:two", "three"))
                .isNotEqualTo(IdempotencyScope.of("one", "two:three"));
        assertThat(scope.toString()).doesNotContain("one", "three");

        // Act & Assert
        assertThatThrownBy(() -> scope.components().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> IdempotencyScope.of(" ")).isInstanceOf(IdempotencyPolicyException.class);
        assertThatThrownBy(() -> IdempotencyScope.of("secret\n"))
                .isInstanceOf(IdempotencyPolicyException.class).hasMessageNotContaining("secret");
    }

    record Greet() implements Command<String> {
    }

    static class RecordingStore implements ScopedCommandExecutionStore {

        final List<IdempotencyScope> scopes = new ArrayList<>();

        CommandSubmission<?> submission;

        @Override
        public <R> CommandExecution<R> executeScoped(IdempotencyScope scope, CommandSubmission<R> submission,
                                                     CommandReceipt candidate, Supplier<R> handler) {
            scopes.add(scope);
            this.submission = submission;
            return new CommandExecution<>(candidate, handler.get());
        }
    }
}
