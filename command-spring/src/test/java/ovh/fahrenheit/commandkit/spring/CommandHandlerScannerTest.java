package ovh.fahrenheit.commandkit.spring;

import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandHandlerNotFoundException;
import ovh.fahrenheit.commandkit.core.Command;

import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandHandlerScannerTest {
    @Test
    void annotatedMethodsAreDiscoveredWithoutExplicitRegistrations() {
        // Act
        contextWith(new SuccessfulHandler()).run(context -> {
            // Assert
            assertThat(context).hasNotFailed();

            // Arrange
            var command = new SampleCommand("Hello");

            // Act
            var receipt = context.getBean(CommandBus.class).dispatch(command);

            // Assert
            assertThat(receipt.content()).isEqualTo(command.content());
        });
    }

    @Test
    void invokesVoidHandlersForCommandsWithoutResults() {
        // Arrange
        var handler = new VoidHandler();

        // Act
        contextWith(handler).run(context -> {
            // Assert
            assertThat(context).hasNotFailed();

            // Act & Assert
            assertThat(context.getBean(CommandBus.class).dispatch(new VoidCommand())).isNull();

            // Assert
            assertThat(handler.calls).hasValue(1);
        });
    }

    @Test
    void duplicateHandlersFailAtStartup() {
        // Act
        contextWith(new SuccessfulHandler(), new SuccessfulHandler()).run(context -> {
            // Assert
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining(
                    "Duplicate command handler: " + SampleCommand.class.getName()
            );
        });
    }

    @ParameterizedTest
    @MethodSource("invalidHandlers")
    void invalidSignaturesFailAtStartup(Object invalid) {
        // Act
        contextWith(invalid).run(context -> {
            // Assert
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining("Invalid @CommandHandler method");
        });
    }

    @Test
    void applicationExceptionsAreNotWrappedInReflectionExceptions() {
        // Arrange
        var failure = new IllegalStateException("Application failure");

        // Act
        contextWith(new FailingHandler(failure)).run(context -> {
            // Assert
            assertThat(context).hasNotFailed();

            // Arrange
            var command = new SampleCommand("Hello");

            // Act & Assert
            assertThatThrownBy(() -> context.getBean(CommandBus.class).dispatch(command))
                    .isSameAs(failure);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void proxyAdviceIsPreserved(boolean classProxy) {
        // Arrange
        var calls = new AtomicInteger();

        var factory = new ProxyFactory(new SuccessfulHandler());

        factory.setInterfaces(HandlerApi.class);
        factory.setProxyTargetClass(classProxy);
        factory.addAdvice((MethodInterceptor) invocation -> {
            calls.incrementAndGet();
            return invocation.proceed();
        });

        // Act
        contextWith(factory.getProxy()).run(context -> {
            // Assert
            assertThat(context).hasNotFailed();

            // Arrange
            var command = new SampleCommand("Hello");

            // Act & Assert
            assertThat(context.getBean(CommandBus.class).dispatch(command).content())
                    .isEqualTo(command.content());

            // Assert
            assertThat(calls).hasValue(1);
        });
    }

    @Test
    void dispatchBeforeStartupIsRejected() {
        // Act & Assert
        assertThatThrownBy(() -> new CommandHandlerScanner().dispatch(
                new SampleCommand("Hello")
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not initialized");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsLazyHandlersAtStartupEvenAlongsideEagerHandlers(boolean mixed) {
        // Arrange
        var runner = new ApplicationContextRunner().withUserConfiguration(ScannerConfiguration.class)
                .withBean("lateHandler", SuccessfulHandler.class, () -> {
                    throw new AssertionError("Lazy handler must not be instantiated");
                }, definition -> definition.setLazyInit(true));
        if (mixed) {
            runner = runner.withBean(VoidHandler.class);
        }

        // Act
        runner.run(context -> {
            // Assert
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasMessageContaining("lateHandler").hasMessageContaining("eager singleton")
                    .hasMessageContaining("@Lazy(false)");
        });
    }

    @Test
    void rejectsHandlerDeclaredByLazyFactoryMethod() {
        // Arrange
        var runner = new ApplicationContextRunner().withUserConfiguration(
                ScannerConfiguration.class, LazyConfiguration.class);

        // Act
        runner.run(context -> {
            // Assert
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasMessageContaining("lazyService")
                    .hasMessageContaining("eager singleton");
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class LazyConfiguration {

        @Bean
        @Lazy
        SuccessfulHandler lazyService() {
            return new SuccessfulHandler();
        }
    }

    @Test
    void rejectsLateHandlersHiddenBehindAnInterfaceAndPreservesTheFrozenBus() {
        // Arrange
        new ApplicationContextRunner().withUserConfiguration(ScannerConfiguration.class)
                .withBean("lateHandler", HandlerApi.class, SuccessfulHandler::new,
                        definition -> definition.setLazyInit(true))
                .run(context -> {
                    // Act & Assert
                    assertThatThrownBy(() -> context.getBean("lateHandler"))
                            .hasStackTraceContaining("eager singleton");
                    assertThatThrownBy(() -> context.getBean(CommandBus.class).dispatch(new SampleCommand("test")))
                            .isInstanceOf(CommandHandlerNotFoundException.class);
                });
    }

    @Test
    void rejectsNonSingletonHandlers() {
        // Act & Assert
        new ApplicationContextRunner().withUserConfiguration(ScannerConfiguration.class)
                .withBean("prototype", SuccessfulHandler.class, SuccessfulHandler::new,
                        definition -> definition.setScope("prototype"))
                .run(context -> assertThatThrownBy(() -> context.getBean("prototype"))
                        .hasStackTraceContaining("eager singleton"));
    }

    @Test
    void rejectsFinalHandlersOnClassProxies() {
        // Arrange
        var factory = new ProxyFactory(new FinalMethodService());
        factory.setProxyTargetClass(true);

        // Act
        contextWith(factory.getProxy()).run(context -> {
            // Assert
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining("cannot advise final");
        });
    }

    static class FinalMethodService {

        @CommandHandler
        public final void handle(VoidCommand command) {
        }
    }

    @Test
    void invokesGenericInterfaceThroughItsErasedJdkProxyMethod() {
        // Arrange
        var factory = new ProxyFactory(new GenericService());

        // Act
        contextWith(factory.getProxy()).run(context -> {
            // Assert
            assertThat(context).hasNotFailed();

            // Act & Assert
            assertThat(context.getBean(CommandBus.class).dispatch(new SampleCommand("hello")))
                    .isEqualTo(new SampleResult("hello"));
        });
    }

    @ParameterizedTest
    @MethodSource("inheritedDeclarations")
    void rejectsAnnotationsOutsideTheConcreteService(Object service) {
        // Act
        contextWith(service).run(context -> {
            // Assert
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining("directly on the concrete service method");
        });
    }

    interface AnnotatedApi {

        @CommandHandler
        SampleResult handle(SampleCommand command);
    }

    static class InterfaceHandler implements AnnotatedApi {

        @Override
        public SampleResult handle(SampleCommand command) {
            return new SampleResult(command.content());
        }
    }

    interface Restricted {

        @CommandAuthorize("hasRole('ADMIN')")
        SampleResult handle(SampleCommand command);
    }

    interface Authenticated {

        @CommandAuthorize("isAuthenticated()")
        SampleResult handle(SampleCommand command);
    }

    static class InheritedHandler extends SuccessfulHandler {
    }

    static class InheritedImplementation extends SuccessfulHandler implements Restricted {
    }

    static class ConflictingRules implements Restricted, Authenticated {

        @Override
        @CommandHandler
        public SampleResult handle(SampleCommand command) {
            return new SampleResult(command.content());
        }
    }

    static abstract class AbstractService {

        @CommandAuthorize("hasRole('ADMIN')")
        public abstract SampleResult handle(SampleCommand command);
    }

    static class OverridingService extends AbstractService {

        @Override
        @CommandHandler
        public SampleResult handle(SampleCommand command) {
            return new SampleResult(command.content());
        }
    }

    interface GenericApi<C extends Command<SampleResult>> {

        SampleResult handle(C command);
    }

    static class GenericService implements GenericApi<SampleCommand> {

        @Override
        @CommandHandler
        public SampleResult handle(SampleCommand command) {
            return new SampleResult(command.content());
        }
    }

    public record SampleCommand(String content) implements Command<SampleResult> {
        public static final String TYPE = "Sample";
    }

    public record SampleResult(String content) {
    }

    @Configuration(proxyBeanMethods = false)
    public static class ScannerConfiguration {
        @Bean
        static CommandHandlerScanner commandHandlerScanner() {
            return new CommandHandlerScanner();
        }
    }

    public interface HandlerApi {
        SampleResult handle(SampleCommand command);
    }

    public static class SuccessfulHandler implements HandlerApi {
        @Override
        @CommandHandler
        public SampleResult handle(SampleCommand command) {
            return new SampleResult(command.content());
        }
    }

    public static class FailingHandler {
        private final RuntimeException failure;

        public FailingHandler(RuntimeException failure) {
            this.failure = failure;
        }

        @CommandHandler
        public SampleResult handle(SampleCommand command) {
            throw failure;
        }
    }

    public static class WrongParameterHandler {
        @CommandHandler
        public SampleResult handle(String command) {
            return null;
        }
    }

    public static class WrongReturnHandler {
        @CommandHandler
        public String handle(SampleCommand command) {
            return "Invalid";
        }
    }

    public record VoidCommand() implements Command<Void> {
    }

    public static class VoidHandler {
        private final AtomicInteger calls = new AtomicInteger();

        @CommandHandler
        public void handle(VoidCommand command) {
            calls.incrementAndGet();
        }
    }

    public static class VoidHandlerForResultCommand {
        @CommandHandler
        public void handle(SampleCommand command) {
        }
    }

    public static class PrivateHandler {
        ////////////////////
        // HELPER METHODS
        ////////////////////

        @CommandHandler
        private SampleResult handle(SampleCommand command) {
            return null;
        }
    }

    public static class StaticHandler {
        @CommandHandler
        public static SampleResult handle(SampleCommand command) {
            return null;
        }
    }

    public static class NoParameterHandler {
        @CommandHandler
        public SampleResult handle() {
            return null;
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static Object[] inheritedDeclarations() {
        return new Object[] {
                new InterfaceHandler(), new InheritedHandler(), new InheritedImplementation(),
                new ConflictingRules(), new OverridingService()
        };
    }

    private static Object[] invalidHandlers() {
        return new Object[] {
                new WrongParameterHandler(), new WrongReturnHandler(), new PrivateHandler(),
                new StaticHandler(), new NoParameterHandler(), new VoidHandlerForResultCommand()
        };
    }

    private ApplicationContextRunner contextWith(Object... handlers) {
        var runner = new ApplicationContextRunner().withUserConfiguration(ScannerConfiguration.class);

        for (int index = 0; index < handlers.length; index++) {
            var handler = handlers[index];

            runner = runner.withBean("handler" + index, Object.class, () -> handler);
        }

        return runner;
    }
}
