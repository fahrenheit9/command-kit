package ovh.fahrenheit.commandkit.example;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DemoApplicationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    @Test
    void repeatedIntentReturnsOriginalReceiptAndConflictingPayloadIsRejected() throws Exception {
        var key = UUID.randomUUID().toString();

        var first = send(key, "Ada").andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();

        var replay = send(key, "Ada").andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();

        assertThat(mapper.readTree(replay)).isEqualTo(mapper.readTree(first));
        assertThat(mapper.readTree(first).get("commandId").asText()).isNotEqualTo(key);

        send(key, "Grace").andExpect(status().isConflict());
    }

    @Test
    void invalidBusinessPayloadIsRejected() throws Exception {
        send(UUID.randomUUID().toString(), "").andExpect(status().isBadRequest());
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private org.springframework.test.web.servlet.ResultActions send(String key, String name) throws Exception {
        var body = mapper.createObjectNode();

        body.put("type", "Greet");
        body.put("idempotencyId", key);
        body.putObject("data").put("name", name);

        return mvc.perform(put("/command").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(body)));
    }
}
