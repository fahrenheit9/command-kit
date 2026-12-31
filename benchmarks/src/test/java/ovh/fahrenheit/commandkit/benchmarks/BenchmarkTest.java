package ovh.fahrenheit.commandkit.benchmarks;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import ovh.fahrenheit.commandkit.core.CommandContext;

import java.security.NoSuchAlgorithmException;

import static org.assertj.core.api.Assertions.assertThat;

class BenchmarkTest {

    private static final String REQUEST_SCHEMA =
            "/paths/~1commands/post/requestBody/content/application~1json/schema";

    @Test
    void generatedAndCachedDocumentsExposeTheSameNames() {
        // Arrange
        var trial = new OpenApiBenchmark();
        trial.commands = 10;
        trial.aliases = 5;
        trial.setup();

        // Act
        var generated = trial.generate().document();
        var served = trial.serve();
        var schema = served.at(REQUEST_SCHEMA);

        // Assert
        assertThat(served).isEqualTo(generated).isNotSameAs(generated);
        assertThat(schema.required("oneOf").size()).isEqualTo(trial.commands);
        assertThat(schema.at("/discriminator/mapping").size()).isEqualTo(trial.commands * (trial.aliases + 1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SHA256", "HMAC"})
    void benchmarkInputsProduceIdenticalFingerprints(String algorithm) throws NoSuchAlgorithmException {
        // Arrange
        var trial = new FingerprintBenchmark();
        trial.bytes = 128;
        trial.algorithm = algorithm;
        trial.setup();

        // Act
        var text = trial.fromString();
        var bytes = trial.fromBytes();

        // Assert
        assertThat(text).isEqualTo(bytes);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 5, 10})
    void pipelineVariantsPerformTheSameBusinessOperation(int count) {
        // Arrange
        var pipeline = new PipelineBenchmark();
        pipeline.setup();
        var interceptors = new PipelineBenchmark.Interceptors();
        interceptors.count = count;
        interceptors.setup();

        // Act
        var expected = pipeline.direct();

        // Assert
        assertThat(expected).isEqualTo("Ada");

        // Act & Assert
        assertThat(pipeline.dispatcher()).isEqualTo(expected);
        assertThat(pipeline.bus()).isEqualTo(expected);
        assertThat(pipeline.validation()).isEqualTo(expected);
        assertThat(pipeline.interceptors(interceptors)).isEqualTo(expected);
        assertThat(pipeline.gateway().result()).isEqualTo(expected);
        assertThat(CommandContext.current()).isEmpty();
    }

    @Test
    void springDispatchUsesTheSameHandler() {
        // Arrange
        var pipeline = new PipelineBenchmark();
        pipeline.setup();
        var spring = new PipelineBenchmark.Spring();
        spring.setup();
        try {
            // Act
            var result = pipeline.spring(spring);

            // Assert
            assertThat(result).isEqualTo(pipeline.direct());
        } finally {
            spring.close();
        }
    }

    @ParameterizedTest
    @EnumSource(TelemetryBenchmark.Instrumentation.class)
    void instrumentationPreservesTheResult(TelemetryBenchmark.Instrumentation instrumentation) {
        // Arrange
        var telemetry = new TelemetryBenchmark();
        telemetry.instrumentation = instrumentation;
        telemetry.setup();
        try {
            // Act
            var execution = telemetry.gateway();

            // Assert
            assertThat(execution.result()).isEqualTo("Ada");
            assertThat(execution.replayed()).isFalse();
            assertThat(CommandContext.current()).isEmpty();
        } finally {
            telemetry.close();
        }
    }

    @Test
    void memoryTrialsKeepWritesFreshAcrossResetsAndReuseTheSeedForReplay() {
        // Arrange
        var memory = new MemoryBenchmark();
        memory.setup();

        // Act
        var first = memory.replay();
        var second = memory.replay();

        // Assert
        assertThat(first.replayed()).isTrue();
        assertThat(second.receipt()).isEqualTo(first.receipt());
        assertThat(second.result()).isEqualTo("Ada");

        // Act & Assert
        for (int i = 0; i < 4100; i++) {
            assertThat(memory.fresh().replayed()).isFalse();
        }
        assertThat(memory.replay().replayed()).isTrue();
    }
}
