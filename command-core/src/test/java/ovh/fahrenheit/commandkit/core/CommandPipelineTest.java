package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ovh.fahrenheit.commandkit.core.internal.CommandDispatcher;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandPipelineTest {

    @Test
    void interceptorsWrapValidationAndHandlerInDeclaredOrder() {
        // Arrange
        var events = new ArrayList<String>();

        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(tracing("outer", events), tracing("inner", events)), List.of(validator(events, false)));

        // Act & Assert
        assertThat(pipeline.dispatch(new SampleCommand())).isEqualTo("result");

        // Assert
        assertThat(events).containsExactly("outer-before", "inner-before", "validate", "handler",
                "inner-after", "outer-after");
    }

    @Test
    void failedValidationStopsHandlerAndPropagatesThroughInterceptor() {
        // Arrange
        var events = new ArrayList<String>();

        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(tracing("outer", events)), List.of(validator(events, true)));

        // Act & Assert
        assertThatThrownBy(() -> pipeline.dispatch(new SampleCommand()))
                .isInstanceOf(CommandValidationException.class)
                .hasMessage("Invalid command");

        // Assert
        assertThat(events).containsExactly("outer-before", "validate", "outer-after");
    }

    @Test
    void targetedInterceptorsAndValidatorsSkipOtherCommands() {
        // Arrange
        var events = new ArrayList<String>();

        CommandInterceptor targeted = new CommandInterceptor() {
            @Override
            public boolean supports(Class<? extends Command<?>> type) {
                return type == SampleCommand.class;
            }

            @Override
            public <R> R intercept(Command<R> command, CommandChain<R> chain) {
                events.add("intercept");
                return chain.proceed();
            }
        };

        var pipeline = new CommandPipeline(bus(() -> "result"), List.of(targeted),
                List.of(validator(events, false)));

        // Act & Assert
        assertThat(pipeline.dispatch(new OtherCommand())).isEqualTo("result");

        // Assert
        assertThat(events).isEmpty();

        // Act & Assert
        assertThat(pipeline.dispatch(new SampleCommand())).isEqualTo("result");

        // Assert
        assertThat(events).containsExactly("intercept", "validate");
    }

    @Test
    void contextCanNarrowButNeverExpandTypeSelection() {
        // Arrange
        var events = new ArrayList<String>();
        var metadata = new CommandMetadata(null, Map.of("region", "eu"));
        var audit = new CommandInterceptor() {
            @Override
            public boolean supports(Class<? extends Command<?>> type) {
                events.add("type");
                return type == SampleCommand.class;
            }

            @Override
            public boolean supports(Class<? extends Command<?>> type, CommandContext context) {
                events.add("context");
                return "eu".equals(context.metadata().attributes().get("region"));
            }

            @Override
            public <R> R intercept(Command<R> command, CommandChain<R> chain) {
                events.add("audit");
                return chain.proceed();
            }
        };

        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(audit), List.of(validator(events, false)));

        // Act
        CommandContext.withMetadata(metadata, () -> pipeline.dispatch(new OtherCommand()));

        // Assert
        assertThat(events).containsExactly("type", "handler");

        // Arrange
        events.clear();

        // Act
        pipeline.dispatch(new SampleCommand());

        // Assert
        assertThat(events).containsExactly("type", "context", "validate", "handler");

        // Arrange
        events.clear();

        // Act
        CommandContext.withMetadata(metadata, () -> pipeline.dispatch(new SampleCommand()));

        // Assert
        assertThat(events).containsExactly("type", "context", "audit", "validate", "handler");
    }

    @Test
    void selectionRunsInReverseRegistrationOrderBeforeAnyInterceptorEnters() {
        // Arrange
        var events = new ArrayList<String>();
        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(selecting("outer", events), selecting("middle", events), selecting("inner", events)),
                List.of(validator(events, false)));

        // Act
        pipeline.dispatch(new SampleCommand());

        // Assert
        assertThat(events).containsExactly(
                "inner-type", "inner-context", "middle-type", "middle-context", "outer-type", "outer-context",
                "outer", "middle", "inner", "validate", "handler");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void selectionFailureAbortsDispatchAndClearsContext(boolean failOnType) {
        // Arrange
        var events = new ArrayList<String>();
        var failure = new IllegalStateException("Selection failed");
        var failing = new CommandInterceptor() {
            @Override
            public boolean supports(Class<? extends Command<?>> type) {
                if (failOnType) {
                    throw failure;
                }

                return true;
            }

            @Override
            public boolean supports(Class<? extends Command<?>> type, CommandContext context) {
                throw failure;
            }

            @Override
            public <R> R intercept(Command<R> command, CommandChain<R> chain) {
                throw new AssertionError("Failed selection reached interception");
            }
        };

        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(selecting("outer", events), failing, selecting("inner", events)),
                List.of(validator(events, false)));

        // Act & Assert
        assertThatThrownBy(() -> pipeline.dispatch(new SampleCommand())).isSameAs(failure);

        // Assert
        assertThat(events).containsExactly("inner-type", "inner-context");
        assertThat(CommandContext.current()).isEmpty();
    }

    @Test
    void shortCircuitReturnsThroughOuterInterceptorWithoutEnteringRemainingStages() {
        // Arrange
        var events = new ArrayList<String>();
        var stop = new CommandInterceptor() {
            @Override
            public <R> R intercept(Command<R> command, CommandChain<R> chain) {
                events.add("stop");
                return null;
            }
        };

        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(tracing("outer", events), stop, tracing("inner", events)), List.of(validator(events, true)));

        // Act
        var result = pipeline.dispatch(new SampleCommand());

        // Assert
        assertThat(result).isNull();
        assertThat(events).containsExactly("outer-before", "stop", "outer-after");
    }

    @Test
    void invalidRegistrationsFailDuringConstruction() {
        // Arrange
        var commands = bus(() -> "result");
        CommandValidator<SampleCommand> unbound = command -> {
        };

        // Act & Assert
        assertThatThrownBy(() -> CommandBus.builder().interceptor(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("Interceptor is required");

        // Act & Assert
        assertThatThrownBy(() -> new CommandPipeline(commands, List.of(), List.of(unbound)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CommandValidator.forType");
    }

    @Test
    void replayChecksAuthorizationBeforeLookupAndSkipsSelection() {
        // Arrange
        var events = new ArrayList<String>();

        var commands = new CommandBus() {
            @Override
            public <R> R dispatch(Command<R> command) {
                throw new AssertionError("Replay reached the handler");
            }
        };

        var interceptor = new CommandInterceptor() {
            @Override
            public boolean supports(Class<? extends Command<?>> type, CommandContext context) {
                events.add("select");
                return false;
            }

            @Override
            public <R> R intercept(Command<R> command, CommandChain<R> chain) {
                throw new AssertionError("Replay reached the interceptor");
            }
        };

        var pipeline = new CommandPipeline(commands, List.of(interceptor), List.of(validator(events, true)));

        var key = new IdempotencyKey(UUID.randomUUID());

        var original = new CommandReceipt(CommandId.random(), key, "Sample", Instant.EPOCH);

        var store = new CommandExecutionStore() {
            @Override
            public <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt candidate,
                                                    Supplier<R> handler) {
                events.add("lookup");
                return new CommandExecution<>(original, null, true);
            }
        };

        var gateway = CommandGateway.builder(pipeline)
                .authorizer(command -> events.add("authorize"))
                .executionStore(store)
                .clock(Clock.systemUTC())
                .build();

        // Act & Assert
        assertThat(gateway.execute(new CommandSubmission<>(new SampleCommand(), "Sample", key,
                CommandFingerprinter.SHA256.fingerprint("{}"))).receipt())
                .isSameAs(original);

        // Assert
        assertThat(events).containsExactly("authorize", "lookup");
    }

    public record SampleCommand() implements Command<String> {
    }

    public record OtherCommand() implements Command<String> {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private CommandInterceptor selecting(String name, List<String> events) {
        return new CommandInterceptor() {
            @Override
            public boolean supports(Class<? extends Command<?>> type) {
                events.add(name + "-type");
                return true;
            }

            @Override
            public boolean supports(Class<? extends Command<?>> type, CommandContext context) {
                events.add(name + "-context");
                return true;
            }

            @Override
            public <R> R intercept(Command<R> command, CommandChain<R> chain) {
                events.add(name);
                return chain.proceed();
            }
        };
    }

    private CommandInterceptor tracing(String name, List<String> events) {
        return new CommandInterceptor() {
            @Override
            public <R> R intercept(Command<R> command, CommandChain<R> chain) {
                events.add(name + "-before");

                try {
                    return chain.proceed();
                } finally {
                    events.add(name + "-after");
                }
            }
        };
    }

    private CommandBus bus(Supplier<String> result) {
        return CommandDispatcher.builder()
                .register(SampleCommand.class, command -> result.get())
                .register(OtherCommand.class, command -> result.get())
                .build();
    }

    private CommandValidator<SampleCommand> validator(List<String> events, boolean reject) {
        return new CommandValidator<>() {
            @Override
            public Class<SampleCommand> commandType() {
                return SampleCommand.class;
            }

            @Override
            public void validate(SampleCommand command) {
                events.add("validate");

                if (reject) {
                    throw new CommandValidationException("Invalid command");
                }
            }
        };
    }
}
