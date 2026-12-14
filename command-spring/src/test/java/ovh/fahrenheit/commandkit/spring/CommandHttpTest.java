package ovh.fahrenheit.commandkit.spring;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ovh.fahrenheit.commandkit.core.*;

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
                "Example", Example.class, "Change", Change.class)));

        mvc = MockMvcBuilders.standaloneSetup(new CommandController(decoder, gateway)).build();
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
    @ValueSource(strings = {"null", "[]", "{}", "{\"content\":42}", "{\"content\":\"Hello\",\"extra\":1}"})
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
        var endpoint = MockMvcBuilders.standaloneSetup(controller).build();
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
                .andExpect(status().isBadRequest());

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
    void businessPayloadCannotOverrideTheRetryKey() throws Exception {
        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content(envelope("Example", "{\"content\":\"Hello\",\"idempotencyId\":null}")))
                .andExpect(status().isBadRequest());

        // Assert
        verifyNoInteractions(gateway);
    }

    @Test
    void conflictingRetryReturnsConflict() throws Exception {
        // Arrange
        when(gateway.execute(any())).thenThrow(new IdempotencyConflictException());

        // Act & Assert
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(envelope("Example", "{\"content\":\"Hello\"}")))
                .andExpect(status().isConflict());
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

    enum Mode {
        ENABLED, DISABLED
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
