package ovh.fahrenheit.commandkit.spring;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandContext;
import ovh.fahrenheit.commandkit.core.CommandMetadataProvider;
import ovh.fahrenheit.commandkit.core.CommandHandler;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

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
    void localBusDispatchesWithoutWebDependencies() {
        // Arrange
        var loader = getClass().getClassLoader();
        assertThat(loader.getResource("ovh/fahrenheit/commandkit/spring/EnableCommandKitWeb.class")).isNull();
        assertThat(loader.getResource("org/springframework/web/servlet/DispatcherServlet.class")).isNull();
        assertThat(loader.getResource("tools/jackson/databind/ObjectMapper.class")).isNull();

        // Act
        context.withUserConfiguration(Local.class).run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandBus.class);

            // Act & Assert
            assertThat(application.getBean(CommandBus.class).dispatch(new Greet("Ada"))).isEqualTo("Ada");
        });
    }

    @EnableCommandKit
    static class Local {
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
}
