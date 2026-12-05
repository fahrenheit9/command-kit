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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DirectCommandHttpTest {
    @Test
    void returnsTypedResultsWithoutRequiringAPrincipal() throws Exception {
        var mvc = mvc();

        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"greet","data":{"name":"Ada"}}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.message").value("Hello Ada"));

        var request = post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"type":"acknowledge","data":{}}
                        """);
        mvc.perform(request).andExpect(status().isNoContent());
    }

    @Test
    void returnsNoContentForVoidWithoutChangingNullForTypedResults() throws Exception {
        var mvc = mvc();

        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"record-visit","data":{}}
                                """))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(""));

        mvc.perform(post("/api/commands").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"optional-greeting","data":{}}
                                """))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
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

    record RecordVisit() implements Command<Void> {
    }

    record OptionalGreeting() implements Command<Greeting> {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private MockMvc mvc() {
        var bus = CommandDispatcher.builder()
                .register(Greet.class, command -> new Greeting("Hello " + command.name()))
                .register(Acknowledge.class, command -> NoResult.INSTANCE)
                .register(RecordVisit.class, command -> null)
                .register(OptionalGreeting.class, command -> null)
                .build();
        var types = new DirectCommandTypeRegistry(Map.of(
                "greet", Greet.class,
                "acknowledge", Acknowledge.class,
                "record-visit", RecordVisit.class,
                "optional-greeting", OptionalGreeting.class));
        return MockMvcBuilders.standaloneSetup(
                new DirectCommandController(types, new DirectCommandDecoder(new ObjectMapper()), bus)).build();
    }
}
