package ovh.fahrenheit.commandkit.example;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.example.infrastructure.InMemoryExecutionStore;
import ovh.fahrenheit.commandkit.spring.CommandController;
import ovh.fahrenheit.commandkit.spring.CommandDecoder;
import ovh.fahrenheit.commandkit.spring.CommandHttpAdvice;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.KeyGenerator;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.COMMANDS_PATH;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.COMMAND_ID_HEADER;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.CONTEXT_PATH;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.REPLAY_HEADER;

class WriteOnlyReplayTest {

    @Test
    void changingOnlyAWriteOnlyInputConflictsWithoutExecutingAgain() throws Exception {
        // Arrange
        var calls = new AtomicInteger();
        var bus = CommandBus.builder().register(Register.class, command -> {
            calls.incrementAndGet();

            return "created";
        }).build();
        var store = new InMemoryExecutionStore();
        var gateway = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(store)
                .clock(Clock.systemUTC())
                .build();
        var types = new CommandTypeRegistry(Map.of("register", Register.class));
        var secret = KeyGenerator.getInstance("HmacSHA256").generateKey();
        var decoder = new CommandDecoder(new JsonMapper(), types, CommandFingerprinter.hmacSha256("test", secret));
        var mvc = MockMvcBuilders.standaloneSetup(new CommandController(decoder, gateway))
                .setControllerAdvice(new CommandHttpAdvice()).build();
        var key = UUID.randomUUID();

        // Act & Assert
        mvc.perform(request(key, "first")).andExpect(status().isOk())
                .andExpect(header().string(REPLAY_HEADER, "false"));
        mvc.perform(request(key, "first")).andExpect(status().isOk())
                .andExpect(header().string(REPLAY_HEADER, "true"));
        mvc.perform(request(key, "second")).andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().doesNotExist(COMMAND_ID_HEADER));

        // Assert
        assertThat(calls).hasValue(1);
    }

    record Register(String name, @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String code)
            implements Command<String> {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private MockHttpServletRequestBuilder request(UUID key, String code) {
        return post(COMMANDS_PATH).contextPath(CONTEXT_PATH).contentType(MediaType.APPLICATION_JSON).content("""
                {"type":"register","data":{"name":"Ada","code":"%s"},"idempotencyId":"%s"}
                """.formatted(code, key));
    }
}
