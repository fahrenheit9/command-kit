package ovh.fahrenheit.commandkit.starter;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import ovh.fahrenheit.commandkit.core.BusinessFailure;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandAuditExtractor;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandContext;
import ovh.fahrenheit.commandkit.core.CommandFailureClassifier;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.CommandValidationException;
import ovh.fahrenheit.commandkit.core.CommandValidator;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;
import ovh.fahrenheit.commandkit.spring.CommandLoggingInterceptor;
import ovh.fahrenheit.commandkit.spring.CommandTelemetry;
import ovh.fahrenheit.commandkit.test.InMemoryCommandExecutionStore;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandTelemetryTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private final ObservationRegistry observations = ObservationRegistry.create();

    private final InMemorySpanExporter spans = InMemorySpanExporter.create();

    private final SdkTracerProvider provider = SdkTracerProvider.builder()
            .addSpanProcessor(SimpleSpanProcessor.create(spans)).build();

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(CommandKitAutoConfiguration.class))
            .withBean(Service.class);

    private final IdempotencyKey key = new IdempotencyKey(UUID.randomUUID());

    @BeforeEach
    void configure() {
        var tracer = new OtelTracer(provider.get("command-kit-test"), new OtelCurrentTraceContext(), event -> { });
        observations.observationConfig()
                .observationHandler(new DefaultMeterObservationHandler(meters))
                .observationHandler(new DefaultTracingObservationHandler(tracer));
    }

    @AfterEach
    void close() {
        provider.close();
        meters.close();
    }

    @Test
    void replayAndConflictDoNotInventExecutions() {
        // Arrange
        var request = request("private payload");
        enabled().run(context -> {
            var gateway = context.getBean(CommandGateway.class);
            var parent = Observation.start("parent", observations);

            // Act
            try (var scope = parent.openScope()) {
                gateway.execute(request);
                gateway.execute(request);

                // Act & Assert
                assertThatThrownBy(() -> gateway.execute(request("different")))
                        .isInstanceOf(IdempotencyConflictException.class);
                assertThat(observations.getCurrentObservation()).isSameAs(parent);
            } finally {
                parent.stop();
            }

            // Assert
            timer("submission", "success", 1);
            timer("submission", "replay", 1);
            timer("submission", "conflict", 1);
            timer("execution", "success", 1);
            var exported = spans.getFinishedSpanItems();
            assertThat(exported).extracting(span -> span.getName()).containsExactly(
                    "commandkit.execution", "commandkit.submission", "commandkit.submission",
                    "commandkit.submission", "parent");
            assertThat(exported.getFirst().getParentSpanId()).isEqualTo(exported.get(1).getSpanId());
            assertThat(exported.subList(1, 4)).allSatisfy(span ->
                    assertThat(span.getParentSpanId()).isEqualTo(exported.getLast().getSpanId()));
            assertThat(exported.get(2).getAttributes().get(AttributeKey.stringKey("outcome"))).isEqualTo("replay");
            assertThat(exported.get(3).getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
            assertThat(exported.toString()).doesNotContain("private payload", "private audit", "external name",
                    key.value().toString());
        });
    }

    @Test
    void businessAndInfrastructureSubmissionsHaveDistinctBoundedOutcomes() {
        // Arrange
        enabled().run(context -> {
            var gateway = context.getBean(CommandGateway.class);

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(request("reject"))).isInstanceOf(Rejected.class);
            assertThatThrownBy(() -> gateway.execute(request("fail"))).isInstanceOf(IllegalStateException.class);

            // Assert
            timer("submission", "business", 1);
            timer("submission", "infrastructure", 1);
            timer("execution", "failure", 2);
            assertThat(observations.getCurrentObservation()).isNull();
            assertThat(spans.getFinishedSpanItems()).hasSize(4).allSatisfy(span ->
                    assertThat(span.toString()).doesNotContain("private failure", "Rejected"));
            assertThat(meters.getMeters()).allSatisfy(meter ->
                    assertThat(meter.getId().getTags()).allSatisfy(tag ->
                            assertThat(tag.getValue()).doesNotContain("private failure", "Rejected")));
        });
    }

    @Test
    void standaloneDispatchAndValidationErrorsHaveBoundedOutcomes() {
        // Arrange
        enabled().run(context -> {
            var bus = context.getBean(CommandBus.class);
            var gateway = context.getBean(CommandGateway.class);

            // Act
            bus.dispatch(new Write("hello"));

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(request("invalid"))).isInstanceOf(CommandValidationException.class);
            assertThatThrownBy(() -> bus.dispatch(new Write("fail"))).hasMessage("private failure");
            assertThatThrownBy(() -> gateway.execute(request("fatal"))).isInstanceOf(AssertionError.class);

            // Assert
            timer("execution", "success", 1);
            timer("execution", "validation", 1);
            timer("execution", "failure", 2);
            timer("submission", "validation", 1);
            timer("submission", "infrastructure", 1);
            assertThat(observations.getCurrentObservation()).isNull();
            assertThat(spans.getFinishedSpanItems()).hasSize(6).allSatisfy(span ->
                    assertThat(span.toString()).doesNotContain("private failure", "private audit", "secret message"));
            assertThat(meters.getMeters()).allSatisfy(meter ->
                    assertThat(meter.getId().getTags()).allSatisfy(tag ->
                            assertThat(tag.getKey()).isIn("error", "outcome")));
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void unavailableHostClassificationKeepsJakartaValidation(boolean throwsException) {
        // Arrange
        var invalid = new ConstraintViolationException(Set.of());
        var bus = CommandBus.builder().register(Write.class, command -> {
            throw invalid;
        }).build();
        var contextRunner = enabled().withBean(CommandBus.class, () -> bus)
                .withBean(CommandFailureClassifier.class, () -> (cause, fallback) -> {
                    if (throwsException) {
                        throw new IllegalStateException("Classifier unavailable");
                    }

                    return null;
                });

        contextRunner.run(context -> {
            var gateway = context.getBean(CommandGateway.class);

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(request("invalid"))).isSameAs(invalid);

            // Assert
            timer("submission", "validation", 1);
            assertThat(observations.getCurrentObservation()).isNull();
        });
    }

    @Test
    void timesEachApplicableValidationAndSkipsAllChecksOnReplay() {
        // Arrange
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var runner = enabled().withBean(Validator.class, factory::getValidator)
                    .withBean(CommandValidator.class, () -> CommandValidator.forType(Write.class, command -> {
                        if (command.value().equals("rejected")) {
                            throw new CommandValidationException("secret message");
                        }
                    }));

            runner.run(context -> {
                var gateway = context.getBean(CommandGateway.class);

                // Act & Assert
                assertThatThrownBy(() -> gateway.execute(request(""))).isInstanceOf(ConstraintViolationException.class);
                assertThatThrownBy(() -> gateway.execute(request("rejected")))
                        .isInstanceOf(CommandValidationException.class);

                // Act
                gateway.execute(request("valid"));
                gateway.execute(request("valid"));

                // Assert
                timer("validation", "validation", 2);
                timer("validation", "success", 3);
                timer("submission", "validation", 2);
                timer("execution", "validation", 2);
                timer("execution", "success", 1);
                timer("submission", "replay", 1);
            });
        }
    }

    @Test
    void nestedGatewayRestoresItsParentScope() {
        // Arrange
        var telemetry = new CommandTelemetry(observations);
        var child = CommandGateway.builder(CommandBus.builder().interceptor(telemetry)
                .register(Write.class, Write::value).build())
                .observer(telemetry)
                .build();
        var parent = CommandGateway.builder(CommandBus.builder().interceptor(telemetry)
                .register(Write.class, command -> child.execute(new CommandSubmission<>(command, "child")).result())
                .build())
                .observer(telemetry)
                .build();

        // Act
        parent.execute(new CommandSubmission<>(new Write("nested"), "parent"));

        // Assert
        var exported = spans.getFinishedSpanItems();
        assertThat(exported).hasSize(4);
        for (int i = 0; i < 3; i++) {
            assertThat(exported.get(i).getParentSpanId()).isEqualTo(exported.get(i + 1).getSpanId());
        }
        assertThat(observations.getCurrentObservation()).isNull();
    }

    @Test
    void loggingRestoresCorrelationAndEmitsOneSanitizedRecordAcrossRetries() {
        // Arrange
        var logger = (Logger) LoggerFactory.getLogger(CommandLoggingInterceptor.class);
        var level = logger.getLevel();
        var logs = new ListAppender<ILoggingEvent>();
        logs.start();
        logger.addAppender(logs);
        logger.setLevel(Level.DEBUG);
        MDC.put("correlationId", "outer");
        try {
            enabled().withPropertyValues("commandkit.logging.enabled=true").run(context -> {
                var gateway = context.getBean(CommandGateway.class);
                var request = request("private payload");

                // Act
                gateway.execute(request);
                gateway.execute(request);

                // Assert
                assertThat(MDC.get("correlationId")).isEqualTo("outer");
                assertThat(logs.list).hasSize(1);
                var values = logs.list.getFirst().getKeyValuePairs().toString();
                assertThat(values).contains("durationNanos", "success", context.getBean(Service.class).correlation)
                        .doesNotContain("private payload", key.value().toString(), "private audit");

                // Act & Assert
                assertThatThrownBy(() -> context.getBean(CommandBus.class).dispatch(new Write("fail")))
                        .hasMessage("private failure");
                assertThat(MDC.get("correlationId")).isEqualTo("outer");
                assertThat(logs.list.getLast().getKeyValuePairs().toString())
                        .contains("failure", "IllegalStateException").doesNotContain("private failure");
                assertThat(logs.list.getLast().getThrowableProxy()).isNull();
            });
        } finally {
            MDC.remove("correlationId");
            logger.setLevel(level);
            logger.detachAppender(logs);
            logs.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void brokenTelemetryPreservesBusinessResultAndOriginalFailure(boolean failOnStart) {
        // Arrange
        var registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new ObservationHandler<Observation.Context>() {
            @Override
            public boolean supportsContext(Observation.Context context) {
                return true;
            }

            @Override
            public void onStart(Observation.Context context) {
                if (failOnStart) {
                    throw new IllegalStateException("Start failed");
                }
            }

            @Override
            public void onStop(Observation.Context context) {
                throw new IllegalStateException("Stop failed");
            }
        });
        var telemetry = new CommandTelemetry(registry);
        var failure = new IllegalArgumentException("Business failure");
        var bus = CommandBus.builder().interceptor(telemetry).register(Write.class, command -> {
            if (command.value().isBlank()) {
                throw failure;
            }

            return command.value();
        }).build();

        // Act & Assert
        assertThat(bus.dispatch(new Write("hello"))).isEqualTo("hello");
        assertThatThrownBy(() -> bus.dispatch(new Write(""))).isSameAs(failure);
        assertThat(registry.getCurrentObservation()).isNull();
    }

    @Test
    void disabledOrMissingInstrumentationLeavesTheBusUsable() {
        // Act
        runner.withBean(ObservationRegistry.class, () -> observations).run(context -> {
            // Assert
            assertThat(context).doesNotHaveBean(CommandTelemetry.class);

            // Act & Assert
            assertThat(context.getBean(CommandBus.class).dispatch(new Write("hello"))).isEqualTo("hello");
            assertThat(meters.getMeters()).isEmpty();
        });

        // Act
        runner.withClassLoader(new FilteredClassLoader("io.micrometer", "io.opentelemetry"))
                .withPropertyValues("commandkit.observation.enabled=true").run(context -> {
                    // Assert
                    assertThat(context).hasNotFailed().doesNotHaveBean("commandTelemetry");

                    // Act & Assert
                    assertThat(context.getBean(CommandBus.class).dispatch(new Write("hello"))).isEqualTo("hello");
                });
    }

    record Write(@NotBlank String value) implements Command<String> {
    }

    static final class Rejected extends RuntimeException implements BusinessFailure {

        Rejected() {
            super("private failure");
        }
    }

    static class Service {

        private String correlation;

        @CommandHandler
        public String handle(Write command) {
            correlation = CommandContext.current().orElseThrow().correlationId().toString();
            if (MDC.get("correlationId") != null) {
                assertThat(MDC.get("correlationId")).isEqualTo(correlation);
            }

            return switch (command.value()) {
                case "invalid" -> throw new CommandValidationException("secret message");
                case "reject" -> throw new Rejected();
                case "fail" -> throw new IllegalStateException("private failure");
                case "fatal" -> throw new AssertionError("private failure");
                default -> command.value();
            };
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private ApplicationContextRunner enabled() {
        return runner.withPropertyValues("commandkit.observation.enabled=true")
                .withBean(ObservationRegistry.class, () -> observations)
                .withBean(InMemoryCommandExecutionStore.class)
                .withBean(CommandAuditExtractor.class, () -> command -> Map.of("field", "private audit"));
    }

    private CommandSubmission<String> request(String value) {
        return new CommandSubmission<>(new Write(value), "external name", key,
                CommandFingerprinter.SHA256.fingerprint(value));
    }

    private void timer(String operation, String outcome, int count) {
        var timer = meters.get("commandkit." + operation).tag("outcome", outcome).timer();
        assertThat(timer.count()).isEqualTo(count);
        assertThat(timer.totalTime(TimeUnit.NANOSECONDS)).isPositive();
    }
}
