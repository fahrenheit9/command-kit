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

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandHandlerScannerTest {
    @Test
    void annotatedMethodsAreDiscoveredWithoutExplicitRegistrations() {
        // Exercise
        contextWith(new SuccessfulHandler()).run(context -> {
            // Verify
            assertThat(context).hasNotFailed();

            // Setup
            var command = new SampleCommand("Hello");

            // Exercise
            var receipt = context.getBean(CommandBus.class).dispatch(command);

            // Verify
            assertThat(receipt.content()).isEqualTo(command.content());
        });
    }

    @Test
    void invokesVoidHandlersForCommandsWithoutResults() {
        // Setup
        var handler = new VoidHandler();

        // Exercise
        contextWith(handler).run(context -> {
            // Verify
            assertThat(context).hasNotFailed();

            // Exercise & Verify
            assertThat(context.getBean(CommandBus.class).dispatch(new VoidCommand())).isNull();

            // Verify
            assertThat(handler.calls).hasValue(1);
        });
    }

    @Test
    void duplicateHandlersFailAtStartup() {
        // Exercise
        contextWith(new SuccessfulHandler(), new SuccessfulHandler()).run(context -> {
            // Verify
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining(
                    "Duplicate command handler: " + SampleCommand.class.getName()
            );
        });
    }

    @ParameterizedTest
    @MethodSource("invalidHandlers")
    void invalidSignaturesFailAtStartup(Object invalid) {
        // Exercise
        contextWith(invalid).run(context -> {
            // Verify
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining("Invalid @CommandHandler method");
        });
    }

    @Test
    void applicationExceptionsAreNotWrappedInReflectionExceptions() {
        // Setup
        var failure = new IllegalStateException("Application failure");

        // Exercise
        contextWith(new FailingHandler(failure)).run(context -> {
            // Verify
            assertThat(context).hasNotFailed();

            // Setup
            var command = new SampleCommand("Hello");

            // Exercise & Verify
            assertThatThrownBy(() -> context.getBean(CommandBus.class).dispatch(command))
                    .isSameAs(failure);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void proxyAdviceIsPreserved(boolean classProxy) {
        // Setup
        var calls = new AtomicInteger();

        var factory = new ProxyFactory(new SuccessfulHandler());

        factory.setInterfaces(HandlerApi.class);
        factory.setProxyTargetClass(classProxy);
        factory.addAdvice((MethodInterceptor) invocation -> {
            calls.incrementAndGet();
            return invocation.proceed();
        });

        // Exercise
        contextWith(factory.getProxy()).run(context -> {
            // Verify
            assertThat(context).hasNotFailed();

            // Setup
            var command = new SampleCommand("Hello");

            // Exercise & Verify
            assertThat(context.getBean(CommandBus.class).dispatch(command).content())
                    .isEqualTo(command.content());

            // Verify
            assertThat(calls).hasValue(1);
        });
    }

    @Test
    void dispatchBeforeStartupIsRejected() {
        // Exercise & Verify
        assertThatThrownBy(() -> new CommandHandlerScanner().dispatch(
                new SampleCommand("Hello")
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not initialized");
    }

    @Test
    void rejectsLateHandlersAndPreservesTheFrozenBus() {
        new ApplicationContextRunner().withUserConfiguration(ScannerConfiguration.class)
                .withBean("lateHandler", SuccessfulHandler.class, SuccessfulHandler::new,
                        definition -> definition.setLazyInit(true))
                .run(context -> {
                    assertThatThrownBy(() -> context.getBean("lateHandler"))
                            .hasStackTraceContaining("eager singleton");
                    assertThatThrownBy(() -> context.getBean(CommandBus.class).dispatch(new SampleCommand("test")))
                            .isInstanceOf(CommandHandlerNotFoundException.class);
                });
    }

    @Test
    void rejectsNonSingletonHandlers() {
        new ApplicationContextRunner().withUserConfiguration(ScannerConfiguration.class)
                .withBean("prototype", SuccessfulHandler.class, SuccessfulHandler::new,
                        definition -> definition.setScope("prototype"))
                .run(context -> assertThatThrownBy(() -> context.getBean("prototype"))
                        .hasStackTraceContaining("eager singleton"));
    }

    @Test
    void rejectsFinalHandlersOnClassProxies() {
        var factory = new ProxyFactory(new FinalMethodService());
        factory.setProxyTargetClass(true);

        contextWith(factory.getProxy()).run(context -> {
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
        var factory = new ProxyFactory(new GenericService());

        contextWith(factory.getProxy()).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(CommandBus.class).dispatch(new SampleCommand("hello")))
                    .isEqualTo(new SampleResult("hello"));
        });
    }

    interface GenericApi<C extends Command<SampleResult>> {

        @CommandHandler
        SampleResult handle(C command);
    }

    static class GenericService implements GenericApi<SampleCommand> {

        @Override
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
