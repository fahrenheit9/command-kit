package ovh.fahrenheit.writ.benchmarks;

import ovh.fahrenheit.writ.benchmarks.PipelineBenchmark.Echo;
import ovh.fahrenheit.writ.benchmarks.PipelineBenchmark.EchoService;
import ovh.fahrenheit.writ.core.CommandAuthorizer;
import ovh.fahrenheit.writ.core.CommandBus;
import ovh.fahrenheit.writ.core.CommandExecution;
import ovh.fahrenheit.writ.core.CommandExecutionStore;
import ovh.fahrenheit.writ.core.CommandFingerprint;
import ovh.fahrenheit.writ.core.CommandFingerprinter;
import ovh.fahrenheit.writ.core.CommandGateway;
import ovh.fahrenheit.writ.core.CommandSubmission;
import ovh.fahrenheit.writ.core.IdempotencyKey;

import java.util.UUID;

/** Use identical business inputs for both stores. Key zero is reserved for replays. */
final class StoreTrial {

    private final Echo command = new Echo("Ada");

    private final CommandFingerprint fingerprint = CommandFingerprinter.SHA256.fingerprint(command.text());

    private final CommandGateway gateway;

    private long sequence;

    StoreTrial(CommandExecutionStore store) {
        var bus = CommandBus.builder().register(Echo.class, new EchoService()::handle).build();
        gateway = CommandGateway.builder(bus).authorizer(CommandAuthorizer.PERMIT_ALL).executionStore(store).build();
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
