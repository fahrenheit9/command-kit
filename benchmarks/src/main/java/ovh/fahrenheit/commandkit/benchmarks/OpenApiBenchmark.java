package ovh.fahrenheit.commandkit.benchmarks;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;
import ovh.fahrenheit.commandkit.spring.openapi.CommandOpenApiController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@State(Scope.Benchmark)
public class OpenApiBenchmark {

    @Param({"10", "100", "500", "1000"})
    public int commands;

    @Param({"0", "1", "5"})
    public int aliases;

    private final JsonMapper mapper = JsonMapper.builder().build();

    private final CommandGateway gateway = new CommandGateway(CommandBus.builder().build());

    private CommandTypeRegistry registry;

    private CommandOpenApiController cached;

    @Setup
    public void setup() {
        var builder = CommandTypeRegistry.builder();
        for (int index = 0; index < commands; index++) {
            var names = new String[aliases];
            for (int alias = 0; alias < aliases; alias++) {
                names[alias] = "alias." + alias + "." + index;
            }
            builder.register("rename." + index, Rename.class, names);
        }

        registry = builder.build();
        cached = generate();
    }

    @Benchmark
    public CommandOpenApiController generate() {
        return new CommandOpenApiController(mapper, registry, gateway, "/commands");
    }

    @Benchmark
    public JsonNode serve() {
        return cached.document();
    }

    public record Rename(long userId, String name) implements Command<String> {
    }
}
