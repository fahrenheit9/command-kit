package ovh.fahrenheit.commandkit.example;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DemoApplicationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void interceptorLogsOnlyTheCommandTypeOnceAcrossRetries(CapturedOutput output) throws Exception {
        // Setup
        var key = UUID.randomUUID().toString();

        // Exercise & Verify
        send(key, "Ada").andExpect(status().isOk());
        send(key, "Ada").andExpect(status().isOk());

        // Verify
        var messages = output.getAll().lines()
                .filter(line -> line.contains("Dispatching command type="))
                .map(line -> line.substring(line.indexOf("Dispatching command type=")))
                .toList();

        assertThat(messages).containsExactly("Dispatching command type=CreateUserCommand");
    }

    @Test
    void unkeyedRequestsExecuteIndependentlyEvenWithAStore() throws Exception {
        // Setup
        var request = mapper.createObjectNode();
        request.put("type", "CreateUser");
        request.putObject("data").put("name", "Unkeyed");

        // Exercise & Verify
        var first = submit(request).andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andReturn().getResponse();

        // Exercise & Verify
        var second = submit(request).andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andReturn().getResponse();

        // Verify
        assertThat(first.getHeader("Command-Id")).isNotEqualTo(second.getHeader("Command-Id"));
        assertThat(first.getContentAsString()).isNotEqualTo(second.getContentAsString());
    }

    @Test
    void repeatedIntentReturnsOriginalResultAndConflictingPayloadIsRejected() throws Exception {
        // Setup
        var key = UUID.randomUUID().toString();

        // Exercise & Verify
        var first = send(key, "Ada")
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andReturn().getResponse();

        // Verify
        var commandId = first.getHeader("Command-Id");
        var userId = mapper.readTree(first.getContentAsString()).required("value").asText();
        assertThat(commandId).isNotBlank().isNotEqualTo(key);
        assertThat(userId).isNotBlank().isNotIn(key, commandId);

        // Exercise & Verify
        send(key, "Ada")
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(header().string("Command-Id", commandId))
                .andExpect(content().json(first.getContentAsString()));

        // Exercise & Verify
        send(key, "Grace").andExpect(status().isConflict());
    }

    @Test
    void invalidBusinessPayloadIsRejected() throws Exception {
        // Exercise & Verify
        send(UUID.randomUUID().toString(), "").andExpect(status().isBadRequest());
    }

    @Test
    void retriesDoNotCreateAnotherUserOrRepeatADeletion() throws Exception {
        // Setup
        var key = UUID.randomUUID().toString();
        var name = "User-" + key;

        // Exercise & Verify
        send(key, name).andExpect(status().isOk());
        send(key, name).andExpect(status().isOk());

        // Exercise
        var users = mapper.readTree(mvc.perform(get("/users")).andReturn().getResponse().getContentAsString());

        // Verify
        var matches = users.valueStream().filter(user -> user.path("name").asText().equals(name)).toList();
        assertThat(matches).hasSize(1);

        // Setup
        var id = matches.getFirst().get("id");
        var rename = mapper.createObjectNode();
        rename.put("type", "RenameUser");
        rename.put("idempotencyId", key);
        rename.putObject("data").put("name", "Grace").set("id", id);

        // Exercise & Verify
        submit(rename).andExpect(status().isConflict());

        // Setup
        rename.put("idempotencyId", UUID.randomUUID().toString());

        // Exercise & Verify
        submit(rename).andExpect(status().isNoContent());
        mvc.perform(get("/users")).andExpect(content().string(org.hamcrest.Matchers.containsString("Grace")));

        // Setup
        var delete = mapper.createObjectNode();
        delete.put("type", "DeleteUser");
        delete.put("idempotencyId", UUID.randomUUID().toString());
        delete.putObject("data").set("id", id);

        // Exercise & Verify
        var firstDelete = submit(delete).andExpect(status().isNoContent())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andReturn().getResponse();

        // Exercise & Verify
        submit(delete).andExpect(status().isNoContent())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(header().string("Command-Id", firstDelete.getHeader("Command-Id")))
                .andExpect(content().string(""));

        // Setup
        delete.put("idempotencyId", UUID.randomUUID().toString());

        // Exercise & Verify
        submit(delete).andExpect(status().isNotFound());
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private org.springframework.test.web.servlet.ResultActions send(String key, String name) throws Exception {
        var body = mapper.createObjectNode();

        body.put("type", "CreateUser");
        body.put("idempotencyId", key);
        body.putObject("data").put("name", name);

        return submit(body);
    }

    private org.springframework.test.web.servlet.ResultActions submit(com.fasterxml.jackson.databind.JsonNode body) throws Exception {
        return mvc.perform(post("/api/commands")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(body)));
    }
}
