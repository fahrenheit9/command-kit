package ovh.fahrenheit.commandkit.spring;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandExecutionStore;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandGateway;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class EnableCommandKitTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withBean(GreetingApplicationService.class);

    @Test
    void localBusDispatchesWithoutHttpBeans() {
        // Exercise
        context.withUserConfiguration(Local.class).run(application -> {
            // Verify
            assertThat(application).hasSingleBean(CommandBus.class).doesNotHaveBean(CommandDecoder.class);

            // Exercise & Verify
            assertThat(application.getBean(CommandBus.class).dispatch(new Greet("Ada"))).isEqualTo("Ada");
        });
    }

    @Test
    void webAnnotationWorksWithoutStorage() {
        // Exercise
        webContext().withUserConfiguration(Web.class).run(application -> {
            // Verify
            assertThat(application).hasSingleBean(CommandController.class)
                    .hasSingleBean(CommandGateway.class);
        });
    }

    @Test
    void webAnnotationUsesHostStorage() {
        // Setup
        var configured = webContext().withBean(CommandExecutionStore.class, () -> mock(CommandExecutionStore.class));

        // Exercise
        configured.withUserConfiguration(Web.class).run(application -> {
            // Verify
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

    static class GreetingApplicationService {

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
