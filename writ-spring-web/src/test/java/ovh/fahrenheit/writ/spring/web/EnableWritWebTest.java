package ovh.fahrenheit.writ.spring.web;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import ovh.fahrenheit.writ.core.Command;
import ovh.fahrenheit.writ.core.CommandBus;
import ovh.fahrenheit.writ.core.CommandContext;
import ovh.fahrenheit.writ.core.CommandSubmission;
import ovh.fahrenheit.writ.core.CommandExecutionStore;
import ovh.fahrenheit.writ.core.CommandHandler;
import ovh.fahrenheit.writ.core.CommandGateway;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class EnableWritWebTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withBean(GreetingApplicationService.class);

    @Test
    void explicitSpringConfigurationResolvesTheLegacyEndpointPath() {
        // Arrange
        var runner = webContext().withPropertyValues("commandkit.web.path=/old")
                .withUserConfiguration(Web.class);

        // Act
        runner.run(application -> {
            // Assert
            assertThat(application.getEnvironment().getProperty("writ.web.path")).isEqualTo("/old");
        });
    }

    @Test
    void webAnnotationWorksWithoutStorage() {
        // Act
        webContext().withUserConfiguration(Web.class).run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandController.class)
                    .hasSingleBean(CommandGateway.class);
        });
    }

    @Test
    void springDispatchPreservesTheGatewayAttemptAndCreatesIndependentDirectAttempts() {
        // Arrange
        webContext().withUserConfiguration(Web.class).run(application -> {
            var gateway = application.getBean(CommandGateway.class);
            var bus = application.getBean(CommandBus.class);

            // Act
            var execution = gateway.execute(new CommandSubmission<>(new Inspect(), "inspect"));
            var direct = bus.dispatch(new Inspect());

            // Assert
            assertThat(execution.result().commandId()).isEqualTo(execution.receipt().commandId());
            assertThat(execution.result().causationId()).isNull();
            assertThat(direct.commandId()).isNotEqualTo(execution.receipt().commandId());
            assertThat(direct.causationId()).isNull();
            assertThat(CommandContext.current()).isEmpty();
        });
    }

    @Test
    void webAnnotationUsesHostStorage() {
        // Arrange
        var configured = webContext().withBean(CommandExecutionStore.class, () -> mock(CommandExecutionStore.class));

        // Act
        configured.withUserConfiguration(Web.class).run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandController.class)
                    .hasSingleBean(CommandGateway.class);
        });
    }

    @EnableWritWeb
    static class Web {
    }

    record Greet(String name) implements Command<String> {
    }

    record Inspect() implements Command<CommandContext> {
    }

    static class GreetingApplicationService {

        @CommandHandler
        public CommandContext inspect(Inspect command) {
            return CommandContext.current().orElseThrow();
        }

        @CommandHandler
        public String handle(Greet command) {
            return command.name();
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private ApplicationContextRunner webContext() {
        return context.withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(CommandTypeRegistry.class, () -> new CommandTypeRegistry(Map.of("greet", Greet.class)));
    }
}
