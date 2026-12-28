package ovh.fahrenheit.commandkit.benchmarks;

import ovh.fahrenheit.commandkit.benchmarks.PipelineBenchmark.Echo;
import ovh.fahrenheit.commandkit.benchmarks.PipelineBenchmark.EchoService;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandExecutionStore;
import ovh.fahrenheit.commandkit.core.CommandFingerprint;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;

import java.time.Clock;
import java.util.UUID;

/** Use identical business inputs for both stores. Key zero is reserved for replays. */
final class StoreTrial {

    private final Echo command = new Echo("Ada");

    private final CommandFingerprint fingerprint = CommandFingerprinter.SHA256.fingerprint(command.text());

    private final CommandGateway gateway;

    private long sequence;

    StoreTrial(CommandExecutionStore store) {
        var bus = CommandBus.builder().register(Echo.class, new EchoService()::handle).build();
        gateway = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL, store, Clock.systemUTC());
        gateway.execute(request(0));
    }

    CommandExecution<String> fresh() {
        return gateway.execute(request(++sequence));
    }

    CommandExecution<String> replay() {
        return gateway.execute(request(0));
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private CommandSubmission<String> request(long key) {
        return new CommandSubmission<>(command, "echo", new IdempotencyKey(new UUID(0, key)), fingerprint);
    }
}
