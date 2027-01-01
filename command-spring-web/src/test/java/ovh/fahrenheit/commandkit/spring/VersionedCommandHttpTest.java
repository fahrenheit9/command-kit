package ovh.fahrenheit.commandkit.spring;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.test.InMemoryCommandExecutionStore;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static ovh.fahrenheit.commandkit.spring.HttpTestContract.COMMANDS_PATH;
import static ovh.fahrenheit.commandkit.spring.HttpTestContract.COMMAND_ID_HEADER;
import static ovh.fahrenheit.commandkit.spring.HttpTestContract.REPLAY_HEADER;

class VersionedCommandHttpTest {

    private static final String DATA = """
            {"first_name":"Ada","last_name":"Lovelace"}
            """;

    private final UUID key = UUID.randomUUID();

    private final AtomicInteger calls = new AtomicInteger();

    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var mapper = JsonMapper.builder().propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build();
        var types = CommandTypeRegistry.builder()
                .versioned("create", 1, Create.class, "legacy")
                .versioned("create", 2, CreateV2.class)
                .build();
        var bus = CommandBus.builder()
                .register(Create.class, command -> {
                    calls.incrementAndGet();
                    return new Created(command.firstName());
                })
                .register(CreateV2.class, command -> {
                    calls.incrementAndGet();
                    return command.firstName().length();
                }).build();
        var gateway = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(new InMemoryCommandExecutionStore())
                .clock(Clock.systemUTC())
                .build();
        var controller = new CommandController(new CommandDecoder(mapper, types), gateway);

        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new CommandHttpAdvice())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .build();
    }

    @Test
    void aliasReplaysCanonicalInputAndUsesHostNamingForBothDirections() throws Exception {
        // Act & Assert
        var first = mvc.perform(request("legacy", DATA, key))
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAY_HEADER, "false"))
                .andExpect(jsonPath("$.display_name").value("Ada"))
                .andReturn().getResponse();

        // Act & Assert
        mvc.perform(request("create.v1", """
                        {"last_name":"Lovelace","first_name":"Ada"}
                        """, key))
                .andExpect(status().isOk())
                .andExpect(header().string(COMMAND_ID_HEADER, first.getHeader(COMMAND_ID_HEADER)))
                .andExpect(header().string(REPLAY_HEADER, "true"))
                .andExpect(content().json(first.getContentAsString()));

        // Act & Assert
        mvc.perform(request("create.v1", DATA.replace("Ada", "Grace"), key))
                .andExpect(status().isConflict());
        mvc.perform(request("create.v2", DATA, key))
                .andExpect(status().isConflict());

        // Assert
        assertThat(calls).hasValue(1);

        // Act & Assert
        mvc.perform(request("create.v2", DATA, UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(content().string("3"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "create.v3", "create.V1", "legacy.v1", "java.lang.Runtime",
            "ovh.fahrenheit.commandkit.spring.VersionedCommandHttpTest$Create"})
    void rejectsUnlistedNamesWithoutInferringVersionsOrClasses(String type) throws Exception {
        // Act & Assert
        mvc.perform(request(type, DATA, key))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).doesNotContain(type));

        // Assert
        assertThat(calls).hasValue(0);
    }

    @Test
    void aliasUsesTheStrictSchemaOfItsOwnVersion() throws Exception {
        // Arrange
        var data = """
                {"first_name":"Ada","last_name":"Lovelace","language":"en"}
                """;

        // Act & Assert
        mvc.perform(request("legacy", data, key)).andExpect(status().isBadRequest());
        mvc.perform(request("create.v2", data, key)).andExpect(status().isOk());

        // Assert
        assertThat(calls).hasValue(1);
    }

    record Create(String firstName, String lastName) implements Command<Created> {
    }

    record Created(String displayName) {
    }

    record CreateV2(String firstName, String lastName, String language) implements Command<Integer> {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private MockHttpServletRequestBuilder request(String type, String data, UUID retryKey) {
        return post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON).content("""
                {"type":"%s","data":%s,"idempotencyId":"%s"}
                """.formatted(type, data, retryKey));
    }
}
