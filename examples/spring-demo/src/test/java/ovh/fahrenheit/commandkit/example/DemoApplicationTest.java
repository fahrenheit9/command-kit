package ovh.fahrenheit.commandkit.example;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import ovh.fahrenheit.commandkit.spring.CommandDecoder;
import ovh.fahrenheit.commandkit.spring.CommandEnvelope;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.COMMANDS_PATH;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.COMMAND_ID_HEADER;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.CONTEXT_PATH;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.REPLAY_HEADER;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.USERS_PATH;

@SpringBootTest
@AutoConfigureMockMvc
class DemoApplicationTest {

    private static final String CREATE_USER_TYPE = "CreateUser";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    @Test
    void bootUsesTheHostHmacKeyOnlyForKeyedRequests(@Autowired CommandDecoder decoder) {
        // Arrange
        var data = mapper.createObjectNode().put("name", "Ada");

        // Act
        var keyed = decoder.decode(new CommandEnvelope(CREATE_USER_TYPE, data, UUID.randomUUID()));
        var direct = decoder.decode(new CommandEnvelope(CREATE_USER_TYPE, data, null));

        // Assert
        assertThat(keyed.fingerprint().value()).startsWith("v1:hmac-sha256:demo:");
        assertThat(direct.fingerprint()).isNull();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void interceptorLogsOnlyTheCommandTypeOnceAcrossRetries(CapturedOutput output) throws Exception {
        // Arrange
        var key = UUID.randomUUID().toString();

        // Act & Assert
        send(key, "Ada").andExpect(status().isOk());
        send(key, "Ada").andExpect(status().isOk());

        // Assert
        var messages = output.getAll().lines()
                .filter(line -> line.contains("Dispatching command type="))
                .map(line -> line.substring(line.indexOf("Dispatching command type=")))
                .toList();

        assertThat(messages).containsExactly("Dispatching command type=CreateUserCommand");
    }

    @Test
    void unkeyedRequestsExecuteIndependentlyEvenWithAStore() throws Exception {
        // Arrange
        var request = mapper.createObjectNode();
        request.put("type", CREATE_USER_TYPE);
        request.putObject("data").put("name", "Unkeyed");

        // Act & Assert
        var first = submit(request).andExpect(status().isOk())
                .andExpect(header().string(REPLAY_HEADER, "false"))
                .andReturn().getResponse();

        // Act & Assert
        var second = submit(request).andExpect(status().isOk())
                .andExpect(header().string(REPLAY_HEADER, "false"))
                .andReturn().getResponse();

        // Assert
        assertThat(first.getHeader(COMMAND_ID_HEADER)).isNotEqualTo(second.getHeader(COMMAND_ID_HEADER));
        assertThat(first.getContentAsString()).isNotEqualTo(second.getContentAsString());
    }

    @Test
    void repeatedIntentReturnsOriginalResultAndConflictingPayloadIsRejected() throws Exception {
        // Arrange
        var key = UUID.randomUUID().toString();

        // Act & Assert
        var first = send(key, "Ada")
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAY_HEADER, "false"))
                .andReturn().getResponse();

        // Assert
        var commandId = first.getHeader(COMMAND_ID_HEADER);
        var correlation = first.getHeader("Correlation-Id");
        assertThat(correlation).isNotBlank().isNotIn(key, commandId);
        var userId = mapper.readTree(first.getContentAsString()).required("value").asString();
        assertThat(commandId).isNotBlank().isNotEqualTo(key);
        assertThat(userId).isNotBlank().isNotIn(key, commandId);

        // Act & Assert
        var replay = send("CreateUser.v1", key, "Ada")
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAY_HEADER, "true"))
                .andExpect(header().string(COMMAND_ID_HEADER, commandId))
                .andExpect(content().json(first.getContentAsString()))
                .andReturn().getResponse();

        // Assert
        assertThat(replay.getHeader("Correlation-Id")).isNotBlank().isNotEqualTo(correlation);

        // Act & Assert
        send(key, "Grace").andExpect(status().isConflict());
    }

    @Test
    void invalidBusinessPayloadIsRejected() throws Exception {
        // Act & Assert
        send(UUID.randomUUID().toString(), "").andExpect(status().isBadRequest());
    }

    @Test
    void retriesDoNotCreateAnotherUserOrRepeatADeletion() throws Exception {
        // Arrange
        var key = UUID.randomUUID().toString();
        var name = "User-" + key;

        // Act & Assert
        send(key, name).andExpect(status().isOk());
        send(key, name).andExpect(status().isOk());

        // Act
        var users = mapper.readTree(mvc.perform(get(USERS_PATH).contextPath(CONTEXT_PATH))
                .andReturn().getResponse().getContentAsString());

        // Assert
        var matches = users.valueStream().filter(user -> user.path("name").asString().equals(name)).toList();
        assertThat(matches).hasSize(1);

        // Arrange
        var id = matches.getFirst().get("id");
        var rename = mapper.createObjectNode();
        rename.put("type", "RenameUser");
        rename.put("idempotencyId", key);
        rename.putObject("data").put("name", "Grace").set("id", id);

        // Act & Assert
        submit(rename).andExpect(status().isConflict());

        // Arrange
        rename.put("idempotencyId", UUID.randomUUID().toString());

        // Act & Assert
        submit(rename).andExpect(status().isNoContent());
        mvc.perform(get(USERS_PATH).contextPath(CONTEXT_PATH))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Grace")));

        // Arrange
        var delete = mapper.createObjectNode();
        delete.put("type", "DeleteUser");
        delete.put("idempotencyId", UUID.randomUUID().toString());
        delete.putObject("data").set("id", id);

        // Act & Assert
        var firstDelete = submit(delete).andExpect(status().isNoContent())
                .andExpect(header().string(REPLAY_HEADER, "false"))
                .andReturn().getResponse();

        // Act & Assert
        submit(delete).andExpect(status().isNoContent())
                .andExpect(header().string(REPLAY_HEADER, "true"))
                .andExpect(header().string(COMMAND_ID_HEADER, firstDelete.getHeader(COMMAND_ID_HEADER)))
                .andExpect(content().string(""));

        // Arrange
        delete.put("idempotencyId", UUID.randomUUID().toString());

        // Act & Assert
        submit(delete).andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private org.springframework.test.web.servlet.ResultActions send(String key, String name) throws Exception {
        return send(CREATE_USER_TYPE, key, name);
    }

    private org.springframework.test.web.servlet.ResultActions send(String type, String key, String name) throws Exception {
        var body = mapper.createObjectNode();

        body.put("type", type);
        body.put("idempotencyId", key);
        body.putObject("data").put("name", name);

        return submit(body);
    }

    private org.springframework.test.web.servlet.ResultActions submit(tools.jackson.databind.JsonNode body) throws Exception {
        return mvc.perform(post(COMMANDS_PATH).contextPath(CONTEXT_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(body)));
    }
}
