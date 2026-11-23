package ovh.fahrenheit.commandkit.spring;

import com.fasterxml.jackson.databind.ObjectMapper;
import ovh.fahrenheit.commandkit.core.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CommandHttpTest {
    private final UUID key = UUID.randomUUID();

    private final UUID commandId = UUID.randomUUID();

    private IdempotentCommandGateway<String> gateway;

    private MockMvc mvc;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        gateway = mock(IdempotentCommandGateway.class);

        var decoder = new CommandDecoder<>(new ObjectMapper(), new CommandTypeRegistry<>(Map.of("Example", Example.class)));

        mvc = MockMvcBuilders.standaloneSetup(new CommandController<>(decoder, gateway))
                .setControllerAdvice(new ConflictAdvice()).build();
    }

    @Test
    void responseSeparatesServerCommandIdFromClientRetryKey() throws Exception {
        when(gateway.submit(any())).thenReturn(new CommandReceipt(new CommandId(commandId),
                new IdempotencyKey(key), "Example", Instant.EPOCH));

        mvc.perform(put("/command").contentType(MediaType.APPLICATION_JSON).content(envelope("Example", "{\"content\":\"Hello\"}")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.commandId").value(commandId.toString()))
                .andExpect(jsonPath("$.idempotencyId").value(key.toString()));

        var captured = ArgumentCaptor.forClass(CommandSubmission.class);

        verify(gateway).submit(captured.capture());
        assertThat(captured.getValue().command()).isEqualTo(new Example("Hello"));
        assertThat(captured.getValue().idempotencyKey().value()).isEqualTo(key);
    }

    @Test
    void unknownTypesAndMalformedPayloadsNeverReachGateway() throws Exception {
        for (var data : new String[] {"null", "[]", "{}", "{\"content\":42}", "{\"content\":\"Hello\",\"extra\":1}"}) {
            mvc.perform(put("/command").contentType(MediaType.APPLICATION_JSON).content(envelope("Example", data)))
                    .andExpect(status().isBadRequest());
        }

        mvc.perform(put("/command").contentType(MediaType.APPLICATION_JSON).content(envelope("java.lang.Runtime", "{}")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(gateway);
    }

    @Test
    void missingRetryKeyIsRejected() throws Exception {
        mvc.perform(put("/command").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"Example\",\"data\":{\"content\":\"Hello\"}}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(gateway);
    }

    @Test
    void businessPayloadCannotOverrideTheRetryKey() throws Exception {
        mvc.perform(put("/command").contentType(MediaType.APPLICATION_JSON)
                        .content(envelope("Example", "{\"content\":\"Hello\",\"idempotencyId\":null}")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(gateway);
    }

    @Test
    void idempotencyConflictPropagatesToHttpAdvice() throws Exception {
        when(gateway.submit(any())).thenThrow(new IdempotencyConflictException());

        mvc.perform(put("/command").contentType(MediaType.APPLICATION_JSON).content(envelope("Example", "{\"content\":\"Hello\"}")))
                .andExpect(status().isConflict());
    }

    public record Example(String content) implements Command<String> {
    }

    @RestControllerAdvice
    public static class ConflictAdvice {
        @ExceptionHandler(IdempotencyConflictException.class)
        @ResponseStatus(HttpStatus.CONFLICT)
        public void conflict() {
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private String envelope(String type, String data) {
        return "{\"type\":\"" + type + "\",\"idempotencyId\":\"" + key + "\",\"data\":" + data + "}";
    }
}
