package ovh.fahrenheit.writ.starter;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Lazy;
import ovh.fahrenheit.writ.core.Command;
import ovh.fahrenheit.writ.core.CommandAuditExtractor;
import ovh.fahrenheit.writ.core.CommandAuthorizer;
import ovh.fahrenheit.writ.core.CommandBus;
import ovh.fahrenheit.writ.core.CommandExecutionStore;
import ovh.fahrenheit.writ.core.CommandFailureClassifier;
import ovh.fahrenheit.writ.core.CommandGateway;
import ovh.fahrenheit.writ.core.CommandObservation;
import ovh.fahrenheit.writ.core.CommandObserver;
import ovh.fahrenheit.writ.core.CommandSubmission;
import ovh.fahrenheit.writ.core.CommandMetadataProvider;
import ovh.fahrenheit.writ.core.IdempotencyPolicy;
import ovh.fahrenheit.writ.core.IdempotencyScope;
import ovh.fahrenheit.writ.core.IdempotencyScopeResolver;
import ovh.fahrenheit.writ.core.CommandHandler;
import ovh.fahrenheit.writ.spring.CommandAccessDeniedException;
import ovh.fahrenheit.writ.spring.CommandAuthorize;
import ovh.fahrenheit.writ.spring.web.CommandController;
import ovh.fahrenheit.writ.spring.web.CommandHttpAdvice;
import ovh.fahrenheit.writ.spring.openapi.CommandOpenApiController;
import ovh.fahrenheit.writ.spring.web.CommandDecoder;
import ovh.fahrenheit.writ.spring.CommandHandlerScanner;
import ovh.fahrenheit.writ.spring.CommandLoggingInterceptor;
import ovh.fahrenheit.writ.spring.web.CommandTypeRegistry;

import java.util.ArrayList;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class WritAutoConfigurationTest {

    private static final String AUTHENTICATION_PROPERTY = "writ.security.require-authentication";

    private static final String REQUIRE_AUTHENTICATION = AUTHENTICATION_PROPERTY + "=true";

    private static final String SECURITY_PACKAGE = "org.springframework.security";

    private final AutoConfigurations configurations = AutoConfigurations.of(
            WritAutoConfiguration.class, WritWebAutoConfiguration.class);

    private final ApplicationContextRunner local = new ApplicationContextRunner().withConfiguration(configurations);

    private final WebApplicationContextRunner mvc = new WebApplicationContextRunner()
            .withConfiguration(configurations)
            .withBean(ObjectMapper.class, ObjectMapper::new);

    private final WebApplicationContextRunner web = mvc
            .withBean(CommandTypeRegistry.class, () -> new CommandTypeRegistry(Map.of()));

    @Test
    void legacyPropertiesEnableWebButCurrentValuesTakePrecedencePerKey() {
        // Arrange
        var context = web.withPropertyValues("commandkit.web.enabled=true",
                "commandkit.web.path=/legacy", "writ.web.path=/current",
                "commandkit.web.openapi.enabled=true", "writ.web.openapi.enabled=false",
                "commandkit.web.validation-details=true");

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandController.class)
                    .doesNotHaveBean(CommandOpenApiController.class);
            var settings = application.getBean(WritProperties.class).web();
            assertThat(settings.path()).isEqualTo("/current");
            assertThat(settings.validationDetails()).isTrue();
        });
    }

    @Test
    void legacyOptOutDisablesTheBusBeforeAutoConfigurationRuns() {
        // Arrange
        var context = local.withPropertyValues("commandkit.enabled=false");

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).doesNotHaveBean(CommandBus.class);
        });
    }

    @Test
    void gatewayUsesHostObserverAndBusinessFailureClassifier() {
        // Arrange
        var events = new ArrayList<CommandObservation>();
        var rejection = new IllegalArgumentException("Business rule");
        var bus = CommandBus.builder().register(Greet.class, command -> {
            throw rejection;
        }).build();
        var runner = local.withBean(CommandBus.class, () -> bus)
                .withBean(CommandObserver.class, () -> events::add)
                .withBean(CommandAuditExtractor.class, () -> command -> Map.of("operation", "greet"))
                .withBean(CommandFailureClassifier.class, () -> (cause, fallback) ->
                        cause == rejection ? CommandObservation.Failure.BUSINESS : fallback);

        runner.run(context -> {
            // Arrange
            var gateway = context.getBean(CommandGateway.class);
            var request = new CommandSubmission<>(new Greet(), "greet");

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(request)).isSameAs(rejection);
            assertThat(events).hasSize(3);
            assertThat(events.getFirst().auditAttributes()).isEmpty();
            assertThat(events.getLast().auditAttributes()).containsEntry("operation", "greet");
            assertThat(events.getLast().failure()).isEqualTo(CommandObservation.Failure.BUSINESS);
        });
    }

    @Test
    void globalLazyInitializationRejectsUndiscoveredHandlers() {
        // Arrange
        var runner = lazyApplication().withBean("greetingService", ProtectedService.class);

        // Act
        runner.run(context -> {
            // Assert
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasMessageContaining("greetingService")
                    .hasMessageContaining("spring.main.lazy-initialization");
        });
    }

    @Test
    void globalLazyInitializationAllowsExplicitlyEagerHandlers() {
        // Arrange
        var runner = lazyApplication().withUserConfiguration(EagerService.class)
                .withBean("unrelated", StringBuilder.class);

        // Act
        runner.run(context -> {
            // Assert
            assertThat(context).hasNotFailed();
            assertThat(context.getBeanFactory().containsSingleton("unrelated")).isFalse();

            // Act & Assert
            assertThat(context.getBean(CommandBus.class).dispatch(new Greet())).isEqualTo("hello");
        });
    }

    @Lazy(false)
    static class EagerService {

        @CommandHandler
        public String handle(Greet command) {
            return "hello";
        }
    }

    @Test
    void globalLazyInitializationAllowsExternalRoutingWithoutLocalHandlers() {
        // Arrange
        var bus = CommandBus.builder().register(Greet.class, command -> "external").build();
        var runner = lazyApplication().withBean(CommandBus.class, () -> bus);

        // Act
        runner.run(context -> {
            // Assert
            assertThat(context).hasNotFailed();

            // Act & Assert
            assertThat(context.getBean(CommandBus.class).dispatch(new Greet())).isEqualTo("external");
        });
    }

    @Test
    void ambiguousMetadataProvidersFailStartup() {
        // Arrange
        var context = local.withBean("first", CommandMetadataProvider.class, () -> Map::of)
                .withBean("second", CommandMetadataProvider.class, () -> Map::of);

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure()).hasStackTraceContaining("CommandMetadataProvider");
        });
    }

    @Test
    void startsWithoutWebOrJackson() {
        // Arrange
        var context = local.withClassLoader(new FilteredClassLoader("org.springframework.web", "tools.jackson"));

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandBus.class)
                    .doesNotHaveBean(CommandLoggingInterceptor.class)
                    .hasSingleBean(CommandGateway.class);
        });
    }

    @Test
    void webStillWorksWhenTheOptionalOpenApiModuleIsAbsent() {
        // Arrange
        var context = web.withClassLoader(new FilteredClassLoader("ovh.fahrenheit.writ.spring.openapi",
                        "io.swagger.v3"))
                .withPropertyValues("writ.web.enabled=true", "writ.web.openapi.enabled=true");

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasNotFailed().hasSingleBean(CommandController.class)
                    .doesNotHaveBean("commandOpenApiController");
        });
    }

    @Test
    void webApplicationExposesNothingByDefault() {
        // Act
        web.run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandBus.class)
                    .doesNotHaveBean(CommandDecoder.class)
                    .doesNotHaveBean(CommandController.class)
                    .doesNotHaveBean(CommandHttpAdvice.class)
                    .doesNotHaveBean(CommandOpenApiController.class);
        });
    }

    @Test
    void disabledStarterExposesNoBusOrController() {
        // Arrange
        var context = web.withPropertyValues("writ.enabled=false", "writ.web.enabled=true");

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).doesNotHaveBean(CommandBus.class)
                    .doesNotHaveBean(CommandGateway.class)
                    .doesNotHaveBean(CommandController.class)
                    .doesNotHaveBean(CommandHttpAdvice.class)
                    .doesNotHaveBean(CommandOpenApiController.class);
        });
    }

    @Test
    void customGatewayReplacesTheDefault() {
        // Arrange
        var gateway = new CommandGateway(CommandBus.builder().build());
        var context = web.withPropertyValues("writ.web.enabled=true")
                .withBean(CommandGateway.class, () -> gateway);

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandController.class).hasSingleBean(CommandGateway.class);
            assertThat(application.getBean(CommandGateway.class)).isSameAs(gateway);
            assertThat(application).doesNotHaveBean(CommandOpenApiController.class);
        });
    }

    @Test
    void customBusReplacesScanner() {
        // Arrange
        var bus = CommandBus.builder().build();

        // Act
        local.withBean(CommandBus.class, () -> bus).run(application -> {
            // Assert
            assertThat(application).doesNotHaveBean(CommandHandlerScanner.class);
            assertThat(application.getBean(CommandBus.class)).isSameAs(bus);
        });
    }

    @Test
    void customBusCannotSilentlyDisableCommandRules() {
        // Arrange
        var context = local.withBean(CommandBus.class, () -> CommandBus.builder().build())
                .withBean(ProtectedService.class);

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure()).hasStackTraceContaining("@CommandAuthorize requires the Writ scanner");
        });
    }

    @Test
    void rejectsAuthenticationDefaultWhenTheHostReplacesTheScanner() {
        // Arrange
        var context = local.withPropertyValues(REQUIRE_AUTHENTICATION)
                .withBean(CommandBus.class, () -> CommandBus.builder().build());

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure())
                    .hasStackTraceContaining(AUTHENTICATION_PROPERTY + " requires the Writ scanner");
        });
    }

    @Test
    void authenticationDefaultRequiresSecurityEvenWithoutAnnotatedHandlers() {
        // Arrange
        var context = local.withBean(LocalService.class).withPropertyValues(REQUIRE_AUTHENTICATION)
                .withClassLoader(new FilteredClassLoader(SECURITY_PACKAGE));

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure())
                    .hasStackTraceContaining(AUTHENTICATION_PROPERTY + " requires spring-security-core");
        });
    }

    @Test
    void programmaticPolicyCoversDirectAndGatewayCallsWithoutSpringSecurity() {
        // Arrange
        var checked = new ArrayList<Command<?>>();
        var denied = new CommandAccessDeniedException(true);
        var command = new Greet();
        var submission = new CommandSubmission<>(command, "greet");
        CommandAuthorizer host = candidate -> {
            checked.add(candidate);
            if (checked.size() > 2) {
                throw denied;
            }
        };
        var context = local.withClassLoader(new FilteredClassLoader(SECURITY_PACKAGE))
                .withBean(LocalService.class).withBean(CommandAuthorizer.class, () -> host);

        context.run(application -> {
            var bus = application.getBean(CommandBus.class);
            var gateway = application.getBean(CommandGateway.class);

            // Act & Assert
            assertThat(bus.dispatch(command)).isEqualTo("Hello");
            assertThat(gateway.execute(submission).result()).isEqualTo("Hello");
            assertThatThrownBy(() -> bus.dispatch(command)).isSameAs(denied);
            assertThatThrownBy(() -> gateway.execute(submission)).isSameAs(denied);

            // Assert
            assertThat(checked).containsExactly(command, command, command, command);
        });
    }

    @Test
    void externalBusStillUsesHostPolicyAtTheDefaultGateway() {
        // Arrange
        var denied = new CommandAccessDeniedException(false);
        var bus = CommandBus.builder().register(Greet.class, command -> "external").build();
        var context = local.withBean(CommandBus.class, () -> bus)
                .withBean(CommandAuthorizer.class, () -> command -> {
                    throw denied;
                });

        context.run(application -> {
            var submission = new CommandSubmission<>(new Greet(), "greet");
            var gateway = application.getBean(CommandGateway.class);

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(submission)).isSameAs(denied);
        });
    }

    @Test
    void requiresAuthenticationOnTheBootBusAndGateway() {
        // Arrange
        var context = local.withBean(LocalService.class).withPropertyValues(REQUIRE_AUTHENTICATION);

        context.run(application -> {
            var command = new Greet();
            var bus = application.getBean(CommandBus.class);
            var gateway = application.getBean(CommandGateway.class);

            // Act & Assert
            assertThatThrownBy(() -> bus.dispatch(command)).isInstanceOf(CommandAccessDeniedException.class);
            assertThatThrownBy(() -> gateway.execute(new CommandSubmission<>(command, "greet")))
                    .isInstanceOf(CommandAccessDeniedException.class);
        });
    }

    @Test
    void missingSecurityDependencyOnlyBlocksProtectedHandlers() {
        // Arrange
        var context = local.withClassLoader(new FilteredClassLoader(SECURITY_PACKAGE));

        // Act & Assert
        context.run(application -> assertThat(application).hasNotFailed());

        // Act
        context.withBean(ProtectedService.class).run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure()).hasStackTraceContaining("@CommandAuthorize requires spring-security-core");
        });
    }

    @Test
    void unkeyedCommandsNeedNoStore() {
        // Arrange
        var context = web.withPropertyValues("writ.web.enabled=true", "writ.logging.enabled=true");

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandController.class)
                    .hasSingleBean(CommandLoggingInterceptor.class)
                    .hasSingleBean(CommandGateway.class);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"optional", "required"})
    void policyRequiresStorageEvenWithoutHttp(String policy) {
        // Arrange
        var context = local.withPropertyValues("writ.idempotency.policy=" + policy);

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure()).hasStackTraceContaining("requires a CommandExecutionStore");
        });
    }

    @Test
    void resolverRejectsLegacyStorageAtStartup() {
        // Act
        local.withBean(CommandExecutionStore.class, () -> mock(CommandExecutionStore.class))
                .withBean(IdempotencyScopeResolver.class, () -> () -> IdempotencyScope.of("workspace"))
                .run(application -> {
                    // Assert
                    assertThat(application).hasFailed();
                    assertThat(application.getStartupFailure())
                            .hasStackTraceContaining("IdempotencyScopeResolver requires a ScopedCommandExecutionStore");
                });
    }

    @Test
    void storeAndWebSupportUseOneGatewayAndOneEndpoint() {
        // Arrange
        var context = web.withPropertyValues("writ.web.enabled=true")
                .withBean(CommandExecutionStore.class, () -> mock(CommandExecutionStore.class));

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandGateway.class)
                    .hasSingleBean(CommandController.class);
        });
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void warnsOncePerMissingCommandClassWithoutBlockingStartup(CapturedOutput output) {
        // Arrange
        var registry = new CommandTypeRegistry(Map.of("greet", Greet.class, "alias", Greet.class,
                "cancel", Cancel.class));

        // Act
        mvc.withPropertyValues("writ.web.enabled=true")
                .withBean(CommandTypeRegistry.class, () -> registry)
                .run(application -> {
                    // Assert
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
    @ExtendWith(OutputCaptureExtension.class)
    void customBusOwnsHttpRouting(CapturedOutput output) {
        // Arrange
        var bus = CommandBus.builder().register(Greet.class, command -> "Hello").build();

        // Act
        mappedWeb().withBean(CommandBus.class, () -> bus).run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandController.class)
                    .doesNotHaveBean(CommandHandlerScanner.class);
            assertThat(output.getAll()).doesNotContain("No handler found for command ");
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @ExtendWith(OutputCaptureExtension.class)
    void customGatewayCanChooseLocalDiagnostics(boolean enabled, CapturedOutput output) {
        // Arrange
        var registry = CommandTypeRegistry.builder().register("greet", Greet.class)
                .register("cancel", Cancel.class, "alias").build();
        var runner = mvc.withPropertyValues("writ.web.enabled=true", "writ.web.check-handlers=" + enabled)
                .withBean(CommandTypeRegistry.class, () -> registry)
                .withBean(LocalService.class)
                .withBean(CommandGateway.class, () -> new CommandGateway(CommandBus.builder().build()));

        // Act
        runner.run(application -> {
            // Assert
            assertThat(application).hasSingleBean(CommandController.class).hasSingleBean(CommandHandlerScanner.class);
            assertThat(output.getAll()).doesNotContain("No handler found for command " + Greet.class.getName());
            var warning = "No handler found for command " + Cancel.class.getName();
            if (enabled) {
                assertThat(output.getAll()).containsOnlyOnce(warning);
            } else {
                assertThat(output.getAll()).doesNotContain(warning);
            }
        });
    }

    @Test
    void customGatewayOwnsItsPolicyAndSkipsStarterBinding() {
        // Arrange
        var gateway = new CommandGateway(mock(CommandBus.class));

        // Act
        local.withBean(CommandGateway.class, () -> gateway)
                .withPropertyValues("writ.idempotency.policy=invalid").run(application -> {
                    // Assert
                    assertThat(application).doesNotHaveBean(WritAutoConfiguration.IdempotencyProperties.class);
                    assertThat(application.getBean(CommandGateway.class)).isSameAs(gateway);
                });
    }

    @Test
    void bindsTypedPolicyForTheDefaultGateway() {
        // Act
        local.withBean(CommandExecutionStore.class, () -> mock(CommandExecutionStore.class))
                .withPropertyValues("writ.idempotency.policy=ReQuIrEd").run(application -> {
                    // Assert
                    var properties = application.getBean(WritAutoConfiguration.IdempotencyProperties.class);
                    assertThat(properties.policy()).isEqualTo(IdempotencyPolicy.REQUIRED);
                    assertThat(application.getBean(CommandGateway.class).idempotencyPolicy()).isEqualTo(properties.policy());
                });
    }

    @Test
    void rejectsInvalidPolicyWithoutEchoingTheValue() {
        // Act
        local.withPropertyValues("writ.idempotency.policy=private-value").run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure())
                    .hasRootCauseMessage("writ.idempotency.policy must be disabled, optional or required");
        });
    }

    @Test
    void rejectsInvalidEndpointPath() {
        // Act
        web.withPropertyValues("writ.web.enabled=true", "writ.web.path=relative")
                .run(application -> {
                    // Assert
                    assertThat(application).hasFailed();
                    assertThat(application.getStartupFailure())
                            .hasStackTraceContaining("writ.web.path must start with /");
                });
    }

    @Test
    void publishesStarterMetadataWithPolicyHints() throws Exception {
        // Arrange
        var mapper = new ObjectMapper();
        var resource = "/META-INF/spring-configuration-metadata.json";

        try (var stream = WritProperties.class.getResourceAsStream(resource)) {
            // Act
            var metadata = mapper.readTree(stream);
            var properties = metadata.required("properties").valueStream()
                    .map(entry -> entry.required("name").asString()).toList();

            // Assert
            assertThat(properties).containsExactlyInAnyOrder("writ.enabled", "writ.logging.enabled",
                    "writ.observation.enabled", "writ.web.enabled", "writ.web.path",
                    "writ.web.openapi.enabled", "writ.web.validation-details",
                    "writ.web.check-handlers", "writ.idempotency.policy", AUTHENTICATION_PROPERTY);
            assertThat(metadata.required("hints").required(0).required("values").valueStream()
                    .map(entry -> entry.required("value").asString()).toList())
                    .containsExactlyInAnyOrder("disabled", "optional", "required");
        }
    }

    static class LocalService {

        @CommandHandler
        public String handle(Greet command) {
            return "Hello";
        }
    }

    static class ProtectedService {

        @CommandHandler
        @CommandAuthorize("isAuthenticated()")
        public String handle(Greet command) {
            return "protected";
        }
    }

    record Greet() implements Command<String> {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private ApplicationContextRunner lazyApplication() {
        return local.withInitializer(context ->
                context.addBeanFactoryPostProcessor(new LazyInitializationBeanFactoryPostProcessor()));
    }

    private WebApplicationContextRunner mappedWeb() {
        return mvc.withPropertyValues("writ.web.enabled=true")
                .withBean(CommandTypeRegistry.class, () -> new CommandTypeRegistry(Map.of("greet", Greet.class)));
    }
}
