package ovh.fahrenheit.commandkit.spring;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandContext;
import ovh.fahrenheit.commandkit.core.CommandMetadataProvider;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.CommandExecutionStore;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandGateway;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class EnableCommandKitTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withBean(GreetingApplicationService.class);

    @Test
    void localDispatchUsesOneProviderWithoutWebConfiguration() {
        // Arrange
        var calls = new AtomicInteger();
        context.withUserConfiguration(Local.class)
                .withBean(CommandMetadataProvider.class, () -> () -> Map.of("pod", "pod-" + calls.incrementAndGet()))
                .run(application -> {
                    var bus = application.getBean(CommandBus.class);

                    // Act
                    var result = bus.dispatch(new Inspect());

                    // Assert
                    assertThat(result.metadata().attributes()).containsEntry("pod", "pod-1");
                    assertThat(calls).hasValue(1);
                });
    }

    @Test
    void localBusDispatchesWithoutHttpBeans() {
        // Act
        context.withUserConfiguration(Local.class).run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandBus.class).doesNotHaveBean(CommandDecoder.class);

            // Act & Assert
            assertThat(application.getBean(CommandBus.class).dispatch(new Greet("Ada"))).isEqualTo("Ada");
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

    @EnableCommandKit
    static class Local {
    }

    @EnableCommandKitWeb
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
