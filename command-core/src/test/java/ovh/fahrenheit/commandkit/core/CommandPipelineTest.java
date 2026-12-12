package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.internal.CommandDispatcher;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandPipelineTest {

    @Test
    void interceptorsWrapValidationAndHandlerInDeclaredOrder() {
        // Setup
        var events = new ArrayList<String>();

        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(tracing("outer", events), tracing("inner", events)), List.of(validator(events, false)));

        // Exercise & Verify
        assertThat(pipeline.dispatch(new SampleCommand())).isEqualTo("result");

        // Verify
        assertThat(events).containsExactly("outer-before", "inner-before", "validate", "handler",
                "inner-after", "outer-after");
    }

    @Test
    void failedValidationStopsHandlerAndPropagatesThroughInterceptor() {
        // Setup
        var events = new ArrayList<String>();

        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(tracing("outer", events)), List.of(validator(events, true)));

        // Exercise & Verify
        assertThatThrownBy(() -> pipeline.dispatch(new SampleCommand()))
                .isInstanceOf(CommandValidationException.class)
                .hasMessage("Invalid command");

        // Verify
        assertThat(events).containsExactly("outer-before", "validate", "outer-after");
    }

    @Test
    void targetedInterceptorsAndValidatorsSkipOtherCommands() {
        // Setup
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

        // Exercise & Verify
        assertThat(pipeline.dispatch(new OtherCommand())).isEqualTo("result");

        // Verify
        assertThat(events).isEmpty();

        // Exercise & Verify
        assertThat(pipeline.dispatch(new SampleCommand())).isEqualTo("result");

        // Verify
        assertThat(events).containsExactly("intercept", "validate");
    }

    @Test
    void replaySkipsTheEntirePipeline() {
        // Setup
        var events = new ArrayList<String>();

        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(tracing("outer", events)), List.of(validator(events, false)));

        var key = new IdempotencyKey(UUID.randomUUID());

        var original = new CommandReceipt(CommandId.random(), key, "Sample", Instant.EPOCH);

        var store = new CommandExecutionStore() {
            @Override
            public <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt candidate,
                                                    Supplier<R> handler) {
                return new CommandExecution<>(original, null, true);
            }
        };

        var gateway = new CommandGateway(pipeline, store, Clock.systemUTC());

        // Exercise & Verify
        assertThat(gateway.execute(new CommandSubmission<>(new SampleCommand(), "Sample", key, "{}")).receipt())
                .isSameAs(original);

        // Verify
        assertThat(events).isEmpty();
    }

    public record SampleCommand() implements Command<String> {
    }

    public record OtherCommand() implements Command<String> {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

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
