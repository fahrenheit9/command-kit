package ovh.fahrenheit.commandkit.spring;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ovh.fahrenheit.commandkit.core.*;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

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
        // Setup
        when(gateway.execute(any())).thenReturn(new CommandExecution<>(
                new CommandReceipt(new CommandId(commandId), new IdempotencyKey(key), "Example", Instant.EPOCH),
                "Hello"));

        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(envelope("Example", "{\"content\":\"Hello\"}")))
                .andExpect(status().isOk())
                .andExpect(header().string("Command-Id", commandId.toString()))
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(content().string("Hello"));

        // Verify
        ArgumentCaptor<CommandSubmission<?>> captured = ArgumentCaptor.captor();

        verify(gateway).execute(captured.capture());
        assertThat(captured.getValue().command()).isEqualTo(new Example("Hello"));
        assertThat(captured.getValue().idempotencyKey().value()).isEqualTo(key);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "{}", "{\"content\":42}", "{\"content\":\"Hello\",\"extra\":1}"})
    void malformedPayloadNeverReachesGateway(String data) throws Exception {
        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(envelope("Example", data)))
                .andExpect(status().isBadRequest());

        // Verify
        verifyNoInteractions(gateway);
    }

    @Test
    void unknownTypeNeverReachesGateway() throws Exception {
        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(envelope("java.lang.Runtime", "{}")))
                .andExpect(status().isBadRequest());

        // Verify
        verifyNoInteractions(gateway);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "42", "\"\"", "\"not-a-uuid\"", "\"1-2-3-4-5\""})
    void malformedRetryKeysNeverFallBackToDirectDispatch(String keyValue) throws Exception {
        // Setup
        var body = """
                {"type":"Example","data":{"content":"Hello"},"idempotencyId":%s}
                """.formatted(keyValue);

        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());

        // Verify
        verifyNoInteractions(gateway);
    }

    @Test
    void policyViolationsAreBadRequests() throws Exception {
        // Setup
        when(gateway.execute(any())).thenThrow(new IdempotencyPolicyException("Key required"));

        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"Example","data":{"content":"Hello"}}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void businessPayloadCannotOverrideTheRetryKey() throws Exception {
        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content(envelope("Example", "{\"content\":\"Hello\",\"idempotencyId\":null}")))
                .andExpect(status().isBadRequest());

        // Verify
        verifyNoInteractions(gateway);
    }

    @Test
    void conflictingRetryReturnsConflict() throws Exception {
        // Setup
        when(gateway.execute(any())).thenThrow(new IdempotencyConflictException());

        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(envelope("Example", "{\"content\":\"Hello\"}")))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsNumericEnumValues() throws Exception {
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content(envelope("Change", "{\"mode\":0}")))
                .andExpect(status().isBadRequest());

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
