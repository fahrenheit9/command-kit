package ovh.fahrenheit.commandkit.starter;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import ovh.fahrenheit.commandkit.core.Command;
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

    private final WebApplicationContextRunner mvc = new WebApplicationContextRunner()
            .withConfiguration(configurations)
            .withBean(ObjectMapper.class, ObjectMapper::new);

    private final WebApplicationContextRunner web = mvc
            .withBean(CommandTypeRegistry.class, () -> new CommandTypeRegistry(Map.of()));

    @Test
    void startsWithoutWebOrJackson() {
        // Setup
        var context = local.withClassLoader(new FilteredClassLoader("org.springframework.web", "tools.jackson"));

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

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void warnsOncePerMissingCommandClassWithoutBlockingStartup(CapturedOutput output) {
        var registry = new CommandTypeRegistry(Map.of("greet", Greet.class, "alias", Greet.class,
                "cancel", Cancel.class));

        mvc.withPropertyValues("commandkit.web.enabled=true")
                .withBean(CommandTypeRegistry.class, () -> registry)
                .run(application -> {
                    assertThat(application).hasSingleBean(CommandController.class);

                    var warnings = output.getAll().lines()
                            .filter(line -> line.contains("WARN") && line.contains("No handler found for command "))
                            .map(line -> line.substring(line.indexOf("No handler found for command ")))
                            .toList();

                    assertThat(warnings).containsExactlyInAnyOrder(
                            "No handler found for command " + Greet.class.getName(),
                            "No handler found for command " + Cancel.class.getName());
                });
    }

    record Cancel() implements Command<Void> {
    }

    @Test
    void customBusOwnsHttpRouting() {
        var bus = CommandBus.builder().register(Greet.class, command -> "Hello").build();

        mappedWeb().withBean(CommandBus.class, () -> bus).run(application -> {
            assertThat(application).hasSingleBean(CommandController.class)
                    .doesNotHaveBean(CommandHandlerScanner.class);
        });
    }

    @Test
    void customGatewayCanRouteOutsideTheLocalScanner() {
        var bus = CommandBus.builder().register(Greet.class, command -> "Hello").build();

        mappedWeb().withBean(CommandGateway.class, () -> new CommandGateway(bus)).run(application -> {
            assertThat(application).hasSingleBean(CommandController.class);
        });
    }

    @Test
    void rejectsInvalidPolicyWithoutEchoingTheValue() {
        local.withPropertyValues("commandkit.idempotency.policy=private-value").run(application -> {
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure())
                    .hasRootCauseMessage("commandkit.idempotency.policy must be disabled, optional or required");
        });
    }

    @Test
    void rejectsInvalidEndpointPath() {
        web.withPropertyValues("commandkit.web.enabled=true", "commandkit.web.path=relative")
                .run(application -> {
                    assertThat(application).hasFailed();
                    assertThat(application.getStartupFailure())
                            .hasStackTraceContaining("commandkit.web.path must start with /");
                });
    }

    @Test
    void publishesStarterMetadataWithPolicyHints() throws Exception {
        var mapper = new ObjectMapper();
        var resource = "/META-INF/spring-configuration-metadata.json";

        try (var stream = CommandKitProperties.class.getResourceAsStream(resource)) {
            var metadata = mapper.readTree(stream);
            var properties = metadata.required("properties").valueStream()
                    .map(entry -> entry.required("name").asString()).toList();

            assertThat(properties).containsExactlyInAnyOrder("commandkit.enabled", "commandkit.logging.enabled",
                    "commandkit.web.enabled", "commandkit.web.path", "commandkit.idempotency.policy");
            assertThat(metadata.required("hints").required(0).required("values").valueStream()
                    .map(entry -> entry.required("value").asString()).toList())
                    .containsExactlyInAnyOrder("disabled", "optional", "required");
        }
    }

    record Greet() implements Command<String> {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private WebApplicationContextRunner mappedWeb() {
        return mvc.withPropertyValues("commandkit.web.enabled=true")
                .withBean(CommandTypeRegistry.class, () -> new CommandTypeRegistry(Map.of("greet", Greet.class)));
    }
}
