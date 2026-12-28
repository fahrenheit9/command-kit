package ovh.fahrenheit.commandkit.benchmarks;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.test.InMemoryCommandExecutionStore;

@State(Scope.Thread)
public class MemoryBenchmark {

    private StoreTrial trial;

    private int remaining;

    @Setup
    public void setup() {
        trial = new StoreTrial(new InMemoryCommandExecutionStore());
        remaining = 4096;
    }

    @Benchmark
    public CommandExecution<String> fresh() {
        // Bound retained receipts during long runs. The occasional reset is timed.
        if (remaining == 0) {
            setup();
        }
        remaining--;

        return trial.fresh();
    }

    @Benchmark
    public CommandExecution<String> replay() {
        return trial.replay();
    }
}
