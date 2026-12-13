package ovh.fahrenheit.commandkit.spring;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.NoResult;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DirectCommandHttpTest {
    @Test
    void returnsTypedResultsWithoutRequiringAPrincipal() throws Exception {
        // Setup
        var mvc = mvc();

        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"greet","data":{"name":"Ada"}}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.message").value("Hello Ada"));
    }

    @Test
    void returnsNoContentForAcknowledgement() throws Exception {
        // Setup
        var mvc = mvc();

        var request = post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"type":"acknowledge","data":{}}
                        """);

        // Exercise & Verify
        mvc.perform(request).andExpect(status().isNoContent());
    }

    @Test
    void returnsNoContentForVoid() throws Exception {
        // Setup
        var mvc = mvc();

        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"record-visit","data":{}}
                                """))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(""));
    }

    @Test
    void returnsOkForNullTypedResult() throws Exception {
        // Setup
        var mvc = mvc();

        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"optional-greeting","data":{}}
                                """))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        """
        {"data":{}}
        """,
        """
        {"type":"missing","data":{}}
        """,
        """
        {"type":"greet","data":{"name":42}}
        """,
        """
        {"type":"greet","data":{}}
        """
    })
    void rejectsUnlistedCommandsAndInvalidData(String body) throws Exception {
        // Setup
        var mvc = mvc();

        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void missingHandlerReturnsAnEmptyServerError() throws Exception {
        // Setup
        var types = new CommandTypeRegistry(Map.of("greet", Greet.class));
        var decoder = new CommandDecoder(new ObjectMapper(), types);
        var gateway = new CommandGateway(CommandBus.builder().build());
        var mvc = MockMvcBuilders.standaloneSetup(new CommandController(decoder, gateway)).build();

        // Exercise & Verify
        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"greet","data":{"name":"Ada"}}
                                """))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(""))
                .andExpect(header().doesNotExist("Command-Id"));
    }

    record Greet(String name) implements Command<Greeting> {
    }

    record Greeting(String message) {
    }

    record Acknowledge() implements Command<NoResult> {
    }

    record RecordVisit() implements Command<Void> {
    }

    record OptionalGreeting() implements Command<Greeting> {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private MockMvc mvc() {
        var bus = CommandBus.builder()
                .register(Greet.class, command -> new Greeting("Hello " + command.name()))
                .register(Acknowledge.class, command -> NoResult.INSTANCE)
                .register(RecordVisit.class, command -> null)
                .register(OptionalGreeting.class, command -> null)
                .build();
        var types = new CommandTypeRegistry(Map.of(
                "greet", Greet.class,
                "acknowledge", Acknowledge.class,
                "record-visit", RecordVisit.class,
                "optional-greeting", OptionalGreeting.class));
        return MockMvcBuilders.standaloneSetup(
                new CommandController(new CommandDecoder(new ObjectMapper(), types), new CommandGateway(bus))).build();
    }
}
