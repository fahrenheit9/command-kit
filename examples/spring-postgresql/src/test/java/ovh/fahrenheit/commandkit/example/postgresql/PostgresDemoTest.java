package ovh.fahrenheit.commandkit.example.postgresql;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;
import ovh.fahrenheit.commandkit.example.user.UserId;
import ovh.fahrenheit.commandkit.example.user.command.CreateUserCommand;
import ovh.fahrenheit.commandkit.test.InMemoryCommandExecutionStore;
import ovh.fahrenheit.commandkit.test.RecordingCommandBus;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresDemoTest {

    @Test
    void demoFingerprintsAllowRetriesAndRejectChangedInputBeforeDispatch() {
        // Arrange
        var secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        var fingerprints = new PostgresDemo().commandFingerprinter(Base64.getEncoder().encodeToString(secret));
        var bus = new RecordingCommandBus();
        var id = new UserId(UUID.randomUUID());
        bus.when(CreateUserCommand.class).thenReturn(id);
        var gateway = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(new InMemoryCommandExecutionStore())
                .clock(Clock.systemUTC())
                .build();
        var key = new IdempotencyKey(UUID.randomUUID());
        var command = new CreateUserCommand("Ada");
        var first = new CommandSubmission<>(command, "CreateUser", key, fingerprints.fingerprint("Ada"));
        var retry = new CommandSubmission<>(command, "CreateUser", key, fingerprints.fingerprint("Ada"));
        var changed = new CommandSubmission<>(new CreateUserCommand("Grace"), "CreateUser", key,
                fingerprints.fingerprint("Grace"));

        // Act
        var created = gateway.execute(first);
        var replay = gateway.execute(retry);

        // Assert
        assertThat(created.result()).isEqualTo(id);
        assertThat(replay).isEqualTo(created.asReplay());

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(changed)).isInstanceOf(IdempotencyConflictException.class);

        // Assert
        bus.assertDispatched(command);
        bus.assertDispatchCount(1);
    }
}
