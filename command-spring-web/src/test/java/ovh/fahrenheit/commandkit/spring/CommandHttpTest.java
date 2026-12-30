package ovh.fahrenheit.commandkit.spring;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ovh.fahrenheit.commandkit.core.*;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CommandHttpTest {
    private final UUID key = UUID.randomUUID();

    private final UUID commandId = UUID.randomUUID();

    private CommandGateway gateway;

    private MockMvc mvc;

    @BeforeEach
    void setup() {
        gateway = mock(CommandGateway.class);

        var decoder = new CommandDecoder(new ObjectMapper(), new CommandTypeRegistry(Map.of(
                "Example", Example.class, "Change", Change.class, "Scalar", Scalar.class)));

        mvc = MockMvcBuilders.standaloneSetup(new CommandController(decoder, gateway))
                .setControllerAdvice(new CommandHttpAdvice()).build();
    }

    @Test
    void responseSeparatesServerCommandIdFromClientRetryKey() throws Exception {
        // Arrange
        when(gateway.execute(any())).thenReturn(new CommandExecution<>(
                new CommandReceipt(new CommandId(commandId), new IdempotencyKey(key), "Example", Instant.EPOCH),
                "Hello"));

        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(envelope("Example", "{\"content\":\"Hello\"}")))
                .andExpect(status().isOk())
                .andExpect(header().string("Command-Id", commandId.toString()))
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(content().string("Hello"));

        // Assert
        ArgumentCaptor<CommandSubmission<?>> captured = ArgumentCaptor.captor();

        verify(gateway).execute(captured.capture());
        assertThat(captured.getValue().command()).isEqualTo(new Example("Hello"));
        assertThat(captured.getValue().idempotencyKey().value()).isEqualTo(key);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "{\"content\":42}", "{\"content\":\"Hello\",\"extra\":1}"})
    void malformedPayloadNeverReachesGateway(String data) throws Exception {
        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(envelope("Example", data)))
                .andExpect(status().isBadRequest());

        // Assert
        verifyNoInteractions(gateway);
    }

    @Test
    void propagatesCorrelationWithoutImportingPrincipalOrOtherHeaders() throws Exception {
        // Arrange
        var seen = new AtomicReference<CommandContext>();
        var bus = CommandBus.builder().register(Example.class, command -> {
            seen.set(CommandContext.current().orElseThrow());
            return command.content();
        }).build();
        var types = new CommandTypeRegistry(Map.of("Example", Example.class));
        var controller = new CommandController(new CommandDecoder(new ObjectMapper(), types), new CommandGateway(bus));
        var endpoint = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new CommandHttpAdvice()).build();
        var correlation = UUID.randomUUID().toString();
        var spoofedId = UUID.randomUUID().toString();

        // Act & Assert
        var response = endpoint.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .principal(() -> "authenticated")
                        .header("Correlation-Id", correlation)
                        .header("Command-Id", spoofedId)
                        .header("Causation-Id", spoofedId)
                        .header("Tenant-Id", "untrusted")
                        .header("Principal-Id", "untrusted")
                        .content("""
                                {"type":"Example","data":{"content":"Hello"}}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Correlation-Id", correlation))
                .andExpect(content().string("Hello"))
                .andReturn().getResponse();

        // Assert
        var context = seen.get();
        assertThat(context.metadata().attributes()).isEmpty();
        assertThat(context.causationId()).isNull();
        assertThat(context.correlationId().toString()).isEqualTo(correlation);
        assertThat(response.getHeader("Command-Id")).isNotEqualTo(spoofedId)
                .isEqualTo(context.commandId().value().toString());
        assertThat(CommandContext.currentMetadata()).isEmpty();
    }

    @Test
    void explicitHostScopeTakesPrecedenceOverRequestMetadata() {
        // Arrange
        var host = new CommandMetadata(null, Map.of("region", "west"));
        var seen = new AtomicReference<CommandMetadata>();

        when(gateway.execute(any())).thenAnswer(invocation -> {
            seen.set(CommandContext.currentMetadata().orElseThrow());

            return new CommandExecution<>(new CommandReceipt(
                    new CommandId(commandId), new IdempotencyKey(key), "Example", Instant.EPOCH), "ok");
        });

        var headers = new HttpHeaders();
        headers.set("Correlation-Id", UUID.randomUUID().toString());
        var mapper = new ObjectMapper();
        var envelope = new CommandEnvelope("Example", mapper.createObjectNode().put("content", "ok"), key);
        var registry = new CommandTypeRegistry(Map.of("Example", Example.class));
        var controller = new CommandController(new CommandDecoder(mapper, registry), gateway);

        // Act
        var response = CommandContext.withMetadata(host, () -> controller.submit(envelope, headers));

        // Assert
        assertThat(seen.get()).isSameAs(host);
        assertThat(response.getHeaders().getFirst("Correlation-Id")).isEqualTo(host.correlationId().toString());
        assertThat(CommandContext.currentMetadata()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not-a-uuid", "1-2-3-4-5"})
    void malformedCorrelationNeverReachesGateway(String value) throws Exception {
        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .header("Correlation-Id", value)
                        .content(envelope("Example", "{\"content\":\"Hello\"}")))
                .andExpect(status().isBadRequest());

        // Assert
        verifyNoInteractions(gateway);
        assertThat(CommandContext.currentMetadata()).isEmpty();
    }

    @Test
    void duplicateCorrelationHeadersAreRejected() throws Exception {
        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .header("Correlation-Id", UUID.randomUUID().toString(), UUID.randomUUID().toString())
                        .content(envelope("Example", "{\"content\":\"Hello\"}")))
                .andExpect(status().isBadRequest());

        // Assert
        verifyNoInteractions(gateway);
    }

    @Test
    void unknownTypeNeverReachesGateway() throws Exception {
        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(envelope("java.lang.Runtime", "{}")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain("java.lang.Runtime", "Exception"));

        // Assert
        verifyNoInteractions(gateway);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "42", "\"\"", "\"not-a-uuid\"", "\"1-2-3-4-5\""})
    void malformedRetryKeysNeverFallBackToDirectDispatch(String keyValue) throws Exception {
        // Arrange
        var body = """
                {"type":"Example","data":{"content":"Hello"},"idempotencyId":%s}
                """.formatted(keyValue);

        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());

        // Assert
        verifyNoInteractions(gateway);
    }

    @Test
    void policyViolationsAreBadRequests() throws Exception {
        // Arrange
        when(gateway.execute(any())).thenThrow(new IdempotencyPolicyException("Key required"));

        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"Example","data":{"content":"Hello"}}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void undeclaredBusinessFieldStillFailsStrictDecoding() throws Exception {
        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content(envelope("Example", "{\"content\":\"Hello\",\"idempotencyId\":null}")))
                .andExpect(status().isBadRequest());

        // Assert
        verifyNoInteractions(gateway);
    }

    @Test
    void incompatibleStoredResultFailsWithoutExposingTheValue() throws Exception {
        // Arrange
        var receipt = new CommandReceipt(new CommandId(commandId), new IdempotencyKey(key), "Example", Instant.EPOCH);
        when(gateway.execute(any())).thenReturn(new CommandExecution<>(receipt, 123456, true));

        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content(envelope("Example", "{}")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").doesNotExist());
    }

    @Test
    void conflictingRetryReturnsConflict() throws Exception {
        // Arrange
        when(gateway.execute(any())).thenThrow(new IdempotencyConflictException());

        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(envelope("Example", "{\"content\":\"Hello\"}")))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void rejectsNumericEnumValues() throws Exception {
        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content(envelope("Change", "{\"mode\":0}")))
                .andExpect(status().isBadRequest());

        // Assert
        verifyNoInteractions(gateway);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"a\\n\\\"b\"", "42", "true", "false"})
    void negotiatedJsonIsAValidScalar(String json) throws Exception {
        // Arrange
        var value = new ObjectMapper().readValue(json, Object.class);
        when(gateway.execute(any())).thenReturn(new CommandExecution<>(
                new CommandReceipt(new CommandId(commandId), null, "Scalar", Instant.EPOCH), value));

        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON).content(envelope("Scalar", "{}")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string(json));
    }

    @Test
    void technicalFailuresDoNotExposeMessagesOrClassNames() throws Exception {
        // Arrange
        when(gateway.execute(any())).thenThrow(new IllegalStateException("private"));

        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON).content(envelope("Example", "{}")))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.title").value("Internal Server Error"))
                .andExpect(jsonPath("$.detail").doesNotExist())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain("private", "Exception", "ovh.fahrenheit"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void invalidHostScopeFailsBeforeStoreAccess(boolean global) throws Exception {
        // Arrange
        var store = mock(ScopedCommandExecutionStore.class);
        var scoped = new CommandGateway(CommandBus.builder().build(), CommandAuthorizer.PERMIT_ALL,
                store, Clock.systemUTC(), IdempotencyPolicy.OPTIONAL,
                () -> global ? IdempotencyScope.GLOBAL : null);
        var types = new CommandTypeRegistry(Map.of("Example", Example.class));
        var controller = new CommandController(new CommandDecoder(new ObjectMapper(), types), scoped);
        var endpoint = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new CommandHttpAdvice()).build();

        // Act & Assert
        endpoint.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content(envelope("Example", "{}")))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.detail").doesNotExist());

        // Assert
        verifyNoInteractions(store);
    }

    @Test
    void hostCanOverrideValidationWithoutDisclosingRejectedValues() throws Exception {
        // Arrange
        var types = new CommandTypeRegistry(Map.of("Example", Example.class));
        var controller = new CommandController(new CommandDecoder(new ObjectMapper(), types), gateway);
        var endpoint = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new CommandHttpAdvice(), new ValidationAdvice()).build();
        when(gateway.execute(any())).thenThrow(new CommandValidationException("private"));

        // Act & Assert
        endpoint.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content(envelope("Example", "{}")))
                .andExpect(status().is(422))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.detail").doesNotExist());
    }

    @Order(0)
    @RestControllerAdvice(assignableTypes = CommandController.class)
    static class ValidationAdvice {

        @ExceptionHandler(CommandValidationException.class)
        ProblemDetail invalid() {
            return ProblemDetail.forStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        }
    }

    enum Mode {
        ENABLED, DISABLED
    }

    record Scalar() implements Command<Object> {
    }

    record Change(Mode mode) implements Command<Void> {
    }

    public record Example(String content) implements Command<String> {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private String envelope(String type, String data) {
        return "{\"type\":\"" + type + "\",\"idempotencyId\":\"" + key + "\",\"data\":" + data + "}";
    }
}
