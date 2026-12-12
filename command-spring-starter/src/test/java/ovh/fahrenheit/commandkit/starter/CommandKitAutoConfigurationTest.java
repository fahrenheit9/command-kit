package ovh.fahrenheit.commandkit.starter;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandExecutionStore;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.spring.CommandController;
import ovh.fahrenheit.commandkit.spring.CommandDecoder;
import ovh.fahrenheit.commandkit.spring.CommandHandlerScanner;
import ovh.fahrenheit.commandkit.spring.CommandLoggingInterceptor;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class CommandKitAutoConfigurationTest {

    private final AutoConfigurations configurations = AutoConfigurations.of(
            CommandKitAutoConfiguration.class, CommandKitWebAutoConfiguration.class);

    private final ApplicationContextRunner local = new ApplicationContextRunner().withConfiguration(configurations);

    private final WebApplicationContextRunner web = new WebApplicationContextRunner()
            .withConfiguration(configurations)
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withBean(CommandTypeRegistry.class, () -> new CommandTypeRegistry(Map.of()));

    @Test
    void startsWithoutWebOrJackson() {
        // Setup
        var context = local.withClassLoader(new FilteredClassLoader("org.springframework.web", "com.fasterxml.jackson"));

        // Exercise
        context.run(application -> {
            // Verify
            assertThat(application).hasSingleBean(CommandBus.class)
                    .doesNotHaveBean(CommandLoggingInterceptor.class)
                    .hasSingleBean(CommandGateway.class);
        });
    }

    @Test
    void webApplicationExposesNothingByDefault() {
        // Exercise
        web.run(application -> {
            // Verify
            assertThat(application).hasSingleBean(CommandBus.class)
                    .doesNotHaveBean(CommandDecoder.class)
                    .doesNotHaveBean(CommandController.class);
        });
    }

    @Test
    void disabledStarterExposesNoBusOrController() {
        // Setup
        var context = web.withPropertyValues("commandkit.enabled=false", "commandkit.web.enabled=true");

        // Exercise
        context.run(application -> {
            // Verify
            assertThat(application).doesNotHaveBean(CommandBus.class)
                    .doesNotHaveBean(CommandGateway.class)
                    .doesNotHaveBean(CommandController.class);
        });
    }

    @Test
    void customGatewayReplacesTheDefault() {
        // Setup
        var gateway = new CommandGateway(CommandBus.builder().build());
        var context = web.withPropertyValues("commandkit.web.enabled=true")
                .withBean(CommandGateway.class, () -> gateway);

        // Exercise
        context.run(application -> {
            // Verify
            assertThat(application).hasSingleBean(CommandController.class).hasSingleBean(CommandGateway.class);
            assertThat(application.getBean(CommandGateway.class)).isSameAs(gateway);
        });
    }

    @Test
    void customBusReplacesScanner() {
        // Setup
        var bus = CommandBus.builder().build();

        // Exercise
        local.withBean(CommandBus.class, () -> bus).run(application -> {
            // Verify
            assertThat(application).doesNotHaveBean(CommandHandlerScanner.class);
            assertThat(application.getBean(CommandBus.class)).isSameAs(bus);
        });
    }

    @Test
    void unkeyedCommandsNeedNoStore() {
        // Setup
        var context = web.withPropertyValues("commandkit.web.enabled=true", "commandkit.logging.enabled=true");

        // Exercise
        context.run(application -> {
            // Verify
            assertThat(application).hasSingleBean(CommandController.class)
                    .hasSingleBean(CommandLoggingInterceptor.class)
                    .hasSingleBean(CommandGateway.class);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"optional", "required"})
    void policyRequiresStorageEvenWithoutHttp(String policy) {
        // Setup
        var context = local.withPropertyValues("commandkit.idempotency.policy=" + policy);

        // Exercise
        context.run(application -> {
            // Verify
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure()).hasStackTraceContaining("requires a CommandExecutionStore");
        });
    }

    @Test
    void storeAndWebSupportUseOneGatewayAndOneEndpoint() {
        // Setup
        var context = web.withPropertyValues("commandkit.web.enabled=true")
                .withBean(CommandExecutionStore.class, () -> mock(CommandExecutionStore.class));

        // Exercise
        context.run(application -> {
            // Verify
            assertThat(application).hasSingleBean(CommandGateway.class)
                    .hasSingleBean(CommandController.class);
        });
    }
}
