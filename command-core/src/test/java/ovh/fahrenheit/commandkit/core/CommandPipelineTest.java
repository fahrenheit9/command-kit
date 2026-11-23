package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.core.internal.CommandDispatcher;
import java.util.function.Supplier;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandPipelineTest {

    @Test
    void interceptorsWrapValidationAndHandlerInDeclaredOrder() {
        var events = new ArrayList<String>();

        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(tracing("outer", events), tracing("inner", events)), List.of(validator(events, false)));

        assertThat(pipeline.dispatch(new SampleCommand())).isEqualTo("result");
        assertThat(events).containsExactly("outer-before", "inner-before", "validate", "handler",
                "inner-after", "outer-after");
    }

    @Test
    void failedValidationStopsHandlerAndPropagatesThroughInterceptor() {
        var events = new ArrayList<String>();

        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(tracing("outer", events)), List.of(validator(events, true)));

        assertThatThrownBy(() -> pipeline.dispatch(new SampleCommand()))
                .isInstanceOf(CommandValidationException.class)
                .hasMessage("Invalid command");
        assertThat(events).containsExactly("outer-before", "validate", "outer-after");
    }

    @Test
    void targetedInterceptorsAndValidatorsSkipOtherCommands() {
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

        assertThat(pipeline.dispatch(new OtherCommand())).isEqualTo("result");
        assertThat(events).isEmpty();
        assertThat(pipeline.dispatch(new SampleCommand())).isEqualTo("result");
        assertThat(events).containsExactly("intercept", "validate");
    }

    @Test
    void replaySkipsTheEntirePipeline() {
        var events = new ArrayList<String>();

        var pipeline = new CommandPipeline(bus(() -> {
            events.add("handler");
            return "result";
        }), List.of(tracing("outer", events)), List.of(validator(events, false)));

        var key = new IdempotencyKey(UUID.randomUUID());

        var original = new CommandReceipt(CommandId.random(), key, "Sample", Instant.EPOCH);

        var gateway = new IdempotentCommandGateway<String>(pipeline,
                (submission, candidate, handler) -> original, Clock.systemUTC());

        assertThat(gateway.submit(new CommandSubmission<>(new SampleCommand(), "Sample", key, "{}")))
                .isSameAs(original);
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
