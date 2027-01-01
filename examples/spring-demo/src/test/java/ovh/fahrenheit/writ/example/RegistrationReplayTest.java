package ovh.fahrenheit.writ.example;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.writ.core.CommandAuthorizer;
import ovh.fahrenheit.writ.core.CommandBus;
import ovh.fahrenheit.writ.core.CommandFingerprinter;
import ovh.fahrenheit.writ.core.CommandGateway;
import ovh.fahrenheit.writ.core.CommandSubmission;
import ovh.fahrenheit.writ.core.IdempotencyKey;
import ovh.fahrenheit.writ.example.infrastructure.InMemoryUserRepository;
import ovh.fahrenheit.writ.example.user.User;
import ovh.fahrenheit.writ.example.user.UserApplicationService;
import ovh.fahrenheit.writ.example.user.command.RegisterUserCommand;
import ovh.fahrenheit.writ.test.InMemoryCommandExecutionStore;

import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RegistrationReplayTest {

    @Test
    void retriesReturnTheRegisteredUserWithoutRegisteringTwice() {
        // Arrange
        var users = new InMemoryUserRepository();
        var service = new UserApplicationService(users);
        var bus = CommandBus.builder().register(RegisterUserCommand.class, service::handle).build();
        var gateway = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(new InMemoryCommandExecutionStore())
                .clock(Clock.systemUTC())
                .build();
        var command = new RegisterUserCommand("Ada", "ada@example.org");
        var request = new CommandSubmission<>(command, "RegisterUser", new IdempotencyKey(UUID.randomUUID()),
                CommandFingerprinter.SHA256.fingerprint("Ada|ada@example.org"));

        // Act
        var first = gateway.execute(request);
        var retry = gateway.execute(request);

        // Assert
        assertThat(retry).isEqualTo(first.asReplay());
        assertThat(users.findAll()).containsExactly(new User(first.result(), "Ada"));
    }
}
