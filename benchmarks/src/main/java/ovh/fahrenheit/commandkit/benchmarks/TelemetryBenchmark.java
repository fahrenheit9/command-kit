package ovh.fahrenheit.commandkit.benchmarks;

import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import ovh.fahrenheit.commandkit.benchmarks.PipelineBenchmark.Echo;
import ovh.fahrenheit.commandkit.benchmarks.PipelineBenchmark.EchoService;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.spring.CommandTelemetry;

@State(Scope.Thread)
public class TelemetryBenchmark {

    public enum Instrumentation {
        METRICS, TRACING, BOTH
    }

    @Param
    public Instrumentation instrumentation;

    private CommandSubmission<String> submission;

    private CommandGateway gateway;

    private SimpleMeterRegistry meters;

    private SdkTracerProvider provider;

    @Setup
    public void setup() {
        var registry = ObservationRegistry.create();
        if (instrumentation != Instrumentation.TRACING) {
            meters = new SimpleMeterRegistry();
            registry.observationConfig().observationHandler(new DefaultMeterObservationHandler(meters));
        }

        if (instrumentation != Instrumentation.METRICS) {
            provider = SdkTracerProvider.builder().build();
            var tracer = new OtelTracer(provider.get("benchmark"), new OtelCurrentTraceContext(), event -> { });
            registry.observationConfig().observationHandler(new DefaultTracingObservationHandler(tracer));
        }

        var telemetry = new CommandTelemetry(registry);
        var bus = CommandBus.builder().register(Echo.class, new EchoService()::handle)
                .interceptor(telemetry).build();
        gateway = CommandGateway.builder(bus).observer(telemetry).build();
        submission = new CommandSubmission<>(new Echo("Ada"), "echo");
    }

    @Benchmark
    public CommandExecution<String> gateway() {
        return gateway.execute(submission);
    }

    @TearDown
    public void close() {
        if (meters != null) {
            meters.close();
        }

        if (provider != null) {
            provider.close();
        }
    }
}
