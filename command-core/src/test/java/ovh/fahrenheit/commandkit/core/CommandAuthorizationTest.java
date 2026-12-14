package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandAuthorizationTest {

    @Test
    void denialPrecedesPolicyScopeStoreAndDispatch() {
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
        var extensions = new CommandGateway.Extensions(() -> Map.of("user", "Alice"), command -> {
            events.add(CommandContext.current().orElseThrow().metadata().attributes().get("user"));

            throw new SecurityException();
        });
        var gateway = new CommandGateway(CommandBus.builder().build(), store, Clock.systemUTC(),
                IdempotencyPolicy.REQUIRED, () -> {
                    events.add("scope");

                    return IdempotencyScope.of("workspace");
                }, extensions);
        var keyed = new CommandSubmission<>(new Read(), "read", new IdempotencyKey(UUID.randomUUID()), "{}");
        var unkeyed = new CommandSubmission<>(new Read(), "read");

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(keyed)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> gateway.execute(unkeyed)).isInstanceOf(SecurityException.class);

        // Assert
        assertThat(events).containsExactly("Alice", "Alice");
        assertThat(CommandContext.current()).isEmpty();
    }

    record Read() implements Command<String> {
    }
}
