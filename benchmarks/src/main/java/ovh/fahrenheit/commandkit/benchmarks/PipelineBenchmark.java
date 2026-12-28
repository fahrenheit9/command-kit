package ovh.fahrenheit.commandkit.benchmarks;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandChain;
import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandInterceptor;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.CommandValidationException;
import ovh.fahrenheit.commandkit.core.internal.CommandDispatcher;
import ovh.fahrenheit.commandkit.spring.EnableCommandKit;

@State(Scope.Thread)
public class PipelineBenchmark {

    private final EchoService service = new EchoService();

    private Echo command;

    private CommandSubmission<String> submission;

    private CommandBus dispatcher;

    private CommandBus bus;

    private CommandBus validated;

    private CommandGateway gateway;

    @Setup
    public void setup() {
        command = new Echo("Ada");
        submission = new CommandSubmission<>(command, "echo");
        dispatcher = CommandDispatcher.builder().register(Echo.class, service::handle).build();
        bus = CommandBus.builder().register(Echo.class, service::handle).build();
        validated = CommandBus.builder().register(Echo.class, service::handle)
                .validator(Echo.class, echo -> {
                    if (echo.text().isBlank()) {
                        throw new CommandValidationException("Text is required");
                    }
                }).build();
        gateway = new CommandGateway(bus);
    }

    @Benchmark
    public String direct() {
        return service.handle(command);
    }

    @Benchmark
    public String dispatcher() {
        return dispatcher.dispatch(command);
    }

    @Benchmark
    public String bus() {
        return bus.dispatch(command);
    }

    @Benchmark
    public String validation() {
        return validated.dispatch(command);
    }

    @Benchmark
    public String interceptors(Interceptors state) {
        return state.bus.dispatch(command);
    }

    @Benchmark
    public String spring(Spring state) {
        return state.bus.dispatch(command);
    }

    @Benchmark
    public CommandExecution<String> gateway() {
        return gateway.execute(submission);
    }

    public record Echo(String text) implements Command<String> {
    }

    public static class EchoService {

        @CommandHandler
        public String handle(Echo command) {
            return command.text();
        }
    }

    @State(Scope.Thread)
    public static class Interceptors {

        @Param({"1", "5", "10"})
        public int count;

        private CommandBus bus;

        @Setup
        public void setup() {
            var builder = CommandBus.builder().register(Echo.class, new EchoService()::handle);
            for (int i = 0; i < count; i++) {
                builder.interceptor(new CommandInterceptor() {
                    @Override
                    public <R> R intercept(Command<R> command, CommandChain<R> chain) {
                        return chain.proceed();
                    }
                });
            }

            bus = builder.build();
        }
    }

    @State(Scope.Thread)
    public static class Spring {

        private AnnotationConfigApplicationContext context;

        private CommandBus bus;

        @Setup
        public void setup() {
            context = new AnnotationConfigApplicationContext(Configuration.class, EchoService.class);
            bus = context.getBean(CommandBus.class);
        }

        @TearDown
        public void close() {
            context.close();
        }

        @EnableCommandKit
        static class Configuration {
        }
    }
}
