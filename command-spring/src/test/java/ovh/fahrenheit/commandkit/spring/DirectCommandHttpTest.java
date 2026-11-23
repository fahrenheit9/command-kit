package ovh.fahrenheit.commandkit.spring;

import com.fasterxml.jackson.databind.ObjectMapper;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.NoResult;
import ovh.fahrenheit.commandkit.core.internal.CommandDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DirectCommandHttpTest {
    @Test
    void returnsTypedResultsAndEnforcesAccessPerCommand() throws Exception {
        var mvc = mvc();

        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"greet","data":{"name":"Ada"}}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.message").value("Hello Ada"));

        var protectedRequest = post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"type":"acknowledge","data":{}}
                        """);
        mvc.perform(protectedRequest).andExpect(status().isUnauthorized());
        mvc.perform(protectedRequest.principal(() -> "user")).andExpect(status().isNoContent());
    }

    @Test
    void rejectsUnlistedCommandsAndInvalidData() throws Exception {
        var mvc = mvc();

        for (var body : new String[] {
                """
                {"type":"missing","data":{}}
                """,
                """
                {"type":"greet","data":{"name":42}}
                """,
                """
                {"type":"greet","data":{}}
                """
        }) {
            mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    record Greet(String name) implements Command<Greeting> {
    }

    record Greeting(String message) {
    }

    record Acknowledge() implements Command<NoResult> {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private MockMvc mvc() {
        var bus = CommandDispatcher.builder()
                .register(Greet.class, command -> new Greeting("Hello " + command.name()))
                .register(Acknowledge.class, command -> NoResult.INSTANCE)
                .build();
        var types = new DirectCommandTypeRegistry(Map.of(
                "greet", new DirectCommandTypeRegistry.Entry(Greet.class, DirectCommandTypeRegistry.Access.PUBLIC),
                "acknowledge", new DirectCommandTypeRegistry.Entry(
                        Acknowledge.class, DirectCommandTypeRegistry.Access.AUTHENTICATED)));
        return MockMvcBuilders.standaloneSetup(
                new DirectCommandController(types, new DirectCommandDecoder(new ObjectMapper()), bus)).build();
    }
}
