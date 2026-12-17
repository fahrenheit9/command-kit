package ovh.fahrenheit.commandkit.spring;

import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandChain;
import ovh.fahrenheit.commandkit.core.CommandContext;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandInterceptor;
import ovh.fahrenheit.commandkit.core.CommandValidationException;
import ovh.fahrenheit.commandkit.core.CommandValidator;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.constraints.NotBlank;

import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandPipelineDiscoveryTest {

    @Test
    void discoversOrderedInterceptorsAndTypedValidators() {
        // Act
        context().run(context -> {
            // Assert
            assertThat(context).hasNotFailed();

            // Arrange
            var commands = context.getBean(CommandBus.class);

            // Act & Assert
            assertThat(commands.dispatch(new SampleCommand("Hello"))).isEqualTo("Hello");

            // Assert
            assertThat(context.getBean(Events.class).values)
                    .containsExactly("outer-before", "inner-before", "validate", "handler",
                            "inner-after", "outer-after");
        });
    }

    @Test
    void equalOrdersKeepSpringRegistrationOrderAndUnwindInReverse() {
        // Arrange
        var runner = context().withUserConfiguration(TiedInterceptors.class);

        // Act
        runner.run(application -> {
            application.getBean(CommandBus.class).dispatch(new SampleCommand("Hello"));

            // Assert
            assertThat(application.getBean(Events.class).values)
                    .containsExactly("outer-before", "z-before", "a-before", "inner-before",
                            "validate", "handler", "inner-after", "a-after", "z-after", "outer-after");
        });
    }

    @Test
    void excludingAnInterceptorLeavesBothValidationStagesActive() {
        // Arrange
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var runner = context().withBean("beanValidator", Validator.class, factory::getValidator)
                    .withBean("excluded", CommandInterceptor.class, () -> new CommandInterceptor() {
                        @Override
                        public boolean supports(Class<? extends Command<?>> type, CommandContext context) {
                            return false;
                        }

                        @Override
                        public <R> R intercept(Command<R> command, CommandChain<R> chain) {
                            throw new AssertionError("Excluded interceptor entered");
                        }
                    });

            // Act
            runner.run(application -> {
                // Arrange
                var commands = application.getBean(CommandBus.class);

                // Act & Assert
                assertThatThrownBy(() -> commands.dispatch(new SampleCommand(" ")))
                        .isInstanceOf(ConstraintViolationException.class);

                // Act & Assert
                assertThatThrownBy(() -> commands.dispatch(new SampleCommand("reject")))
                        .isInstanceOf(CommandValidationException.class);

                // Assert
                assertThat(application.getBean(Events.class).values)
                        .containsOnlyOnce("validate")
                        .doesNotContain("handler");
            });
        }
    }

    @Test
    void discoveredValidatorCanRejectBeforeHandlerExecution() {
        // Arrange
        context().run(context -> {
            // Act & Assert
            assertThatThrownBy(() -> context.getBean(CommandBus.class).dispatch(new SampleCommand("reject")))
                    .isInstanceOf(CommandValidationException.class);

            // Assert
            assertThat(context.getBean(Events.class).values)
                    .containsExactly("outer-before", "inner-before", "validate", "inner-after", "outer-after");
        });
    }

    @Test
    void validatesJakartaConstraintsInsideInterceptors() {
        // Arrange
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            // Act
            context().withBean("beanValidator", Validator.class, factory::getValidator).run(context -> {
                // Assert
                assertThat(context).hasNotFailed();

                // Act & Assert
                assertThatThrownBy(() -> context.getBean(CommandBus.class).dispatch(new SampleCommand(" ")))
                        .isInstanceOf(ConstraintViolationException.class);

                // Assert
                assertThat(context.getBean(Events.class).values)
                        .containsExactly("outer-before", "inner-before", "inner-after", "outer-after");
            });
        }
    }

    @Test
    void infersTheValidatorTargetThroughAJdkProxy() {
        // Arrange
        var events = new Events();
        var factory = new ProxyFactory(new SampleValidator(events));
        factory.setInterfaces(CommandValidator.class);

        var runner = context().withBean("proxiedValidator", CommandValidator.class,
                () -> (CommandValidator<?>) factory.getProxy());

        // Act
        runner.run(application -> {
            application.getBean(CommandBus.class).dispatch(new SampleCommand("Hello"));

            // Assert
            assertThat(events.values).containsExactly("validate");
        });
    }

    @Test
    void erasedValidatorFailsAtStartupWithBindingInstructions() {
        // Arrange
        CommandValidator<SampleCommand> erased = command -> {
        };

        // Act
        context().withBean("unbound", CommandValidator.class, () -> erased).run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure()).hasStackTraceContaining("CommandValidator.forType");
        });
    }

    public record SampleCommand(@NotBlank String content) implements Command<String> {
    }

    public static class Events {

        final List<String> values = new ArrayList<>();
    }

    public static class Handler {

        private final Events events;

        public Handler(Events events) {
            this.events = events;
        }

        @CommandHandler
        public String handle(SampleCommand command) {
            events.values.add("handler");
            return command.content();
        }
    }

    public static class SampleValidator implements CommandValidator<SampleCommand> {

        private final Events events;

        public SampleValidator(Events events) {
            this.events = events;
        }

        @Override
        public void validate(SampleCommand command) {
            events.values.add("validate");

            if (command.content().equals("reject")) {
                throw new CommandValidationException("Command rejected");
            }
        }
    }

    public static class TracingInterceptor implements CommandInterceptor {

        private final Events events;

        private final String name;

        public TracingInterceptor(Events events, String name) {
            this.events = events;
            this.name = name;
        }

        @Override
        public <R> R intercept(Command<R> command, CommandChain<R> chain) {
            events.values.add(name + "-before");

            try {
                return chain.proceed();
            } finally {
                events.values.add(name + "-after");
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    public static class TiedInterceptors {

        @Bean
        @Order(15)
        CommandInterceptor z(Events events) {
            return new TracingInterceptor(events, "z");
        }

        @Bean
        @Order(15)
        CommandInterceptor a(Events events) {
            return new TracingInterceptor(events, "a");
        }
    }

    @Configuration(proxyBeanMethods = false)
    public static class ConfigurationUnderTest {

        @Bean
        static CommandHandlerScanner scanner() {
            return new CommandHandlerScanner();
        }

        @Bean
        Events events() {
            return new Events();
        }

        @Bean
        Handler handler(Events events) {
            return new Handler(events);
        }

        @Bean
        SampleValidator validator(Events events) {
            return new SampleValidator(events);
        }

        @Bean
        @Order(20)
        CommandInterceptor inner(Events events) {
            return new TracingInterceptor(events, "inner");
        }

        @Bean
        @Order(10)
        CommandInterceptor outer(Events events) {
            return new TracingInterceptor(events, "outer");
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private ApplicationContextRunner context() {
        return new ApplicationContextRunner().withUserConfiguration(ConfigurationUnderTest.class);
    }
}
