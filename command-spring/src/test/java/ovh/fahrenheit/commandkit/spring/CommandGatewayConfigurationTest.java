package ovh.fahrenheit.commandkit.spring;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicy;
import ovh.fahrenheit.commandkit.test.InMemoryCommandExecutionStore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class CommandGatewayConfigurationTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(CommandGatewayConfiguration.class)
            .withBean(CommandBus.class, () -> mock(CommandBus.class));

    @Test
    void defaultsDependOnTheStore() {
        // Act
        context.run(application -> {
            // Assert
            assertThat(application.getBean(CommandGateway.class).idempotencyPolicy())
                    .isEqualTo(IdempotencyPolicy.DISABLED);
        });

        // Act
        context.withBean(InMemoryCommandExecutionStore.class).run(application -> {
            // Assert
            assertThat(application.getBean(CommandGateway.class).idempotencyPolicy())
                    .isEqualTo(IdempotencyPolicy.OPTIONAL);
        });
    }

    @Test
    void explicitPolicyOverridesStoreDefault() {
        // Act
        context.withBean(InMemoryCommandExecutionStore.class)
                .withPropertyValues("commandkit.idempotency.policy=ReQuIrEd").run(application -> {
                    // Assert
                    assertThat(application.getBean(CommandGateway.class).idempotencyPolicy())
                            .isEqualTo(IdempotencyPolicy.REQUIRED);
                });
    }

    @Test
    void rejectsUnknownPolicy() {
        // Act
        context.withPropertyValues("commandkit.idempotency.policy=invalid").run(application -> {
            // Assert
            assertThat(application.getStartupFailure())
                    .hasRootCauseMessage("commandkit.idempotency.policy must be disabled, optional or required");
        });
    }
}
