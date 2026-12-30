package ovh.fahrenheit.commandkit.starter;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.NoResult;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;
import ovh.fahrenheit.commandkit.test.InMemoryCommandExecutionStore;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static ovh.fahrenheit.commandkit.starter.HttpTestContract.COMMANDS_PATH;
import static ovh.fahrenheit.commandkit.starter.HttpTestContract.COMMAND_ID_HEADER;
import static ovh.fahrenheit.commandkit.starter.HttpTestContract.CUSTOM_COMMANDS_PATH;
import static ovh.fahrenheit.commandkit.starter.HttpTestContract.CUSTOM_OPENAPI_PATH;
import static ovh.fahrenheit.commandkit.starter.HttpTestContract.OPENAPI_SUFFIX;
import static ovh.fahrenheit.commandkit.starter.HttpTestContract.REPLAY_HEADER;

@SpringBootTest(classes = CommandOpenApiTest.Application.class, properties = {
        "commandkit.web.enabled=true",
        "commandkit.web.openapi.enabled=true",
        "commandkit.web.validation-details=true",
        "commandkit.web.path=" + CUSTOM_COMMANDS_PATH,
        "spring.jackson.property-naming-strategy=SNAKE_CASE"
})
class CommandOpenApiTest {

    private static final String CORRELATION_ID_HEADER = "Correlation-Id";

    @Autowired
    private ObjectMapper mapper;

    @Test
    void generatedContractMatchesMvcTraffic(@Autowired WebApplicationContext context) throws Exception {
        // Arrange
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        var fixture = mapper.createObjectNode();
        var samples = fixture.putArray("samples");
        var key = UUID.randomUUID();

        // Act
        var response = mvc.perform(get(CUSTOM_OPENAPI_PATH)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var document = mapper.readTree(response);
        fixture.set("document", document);

        // Assert
        assertThat(response).doesNotContain("ovh.fahrenheit", "CreateAccount", "InternalOnly", "AccountView", "secret");
        assertThat(document.at("/servers/0/url").asString()).isEqualTo("/");
        assertThat(document.required("paths").propertyNames()).containsExactly(CUSTOM_COMMANDS_PATH);
        var operation = document.required("paths").required(CUSTOM_COMMANDS_PATH).required("post");
        var badRequest = operation.at("/responses/400/content/application~1problem+json/schema/properties");
        assertThat(badRequest.at("/errors/items/properties/field/type").asString()).isEqualTo("string");
        assertThat(badRequest.at("/code/type").asString()).isEqualTo("string");
        assertThat(operation.at("/responses/500/content/application~1problem+json/schema/properties").isMissingNode())
                .isTrue();
        var schema = operation.at("/requestBody/content/application~1json/schema");
        var mapping = schema.at("/discriminator/mapping");
        assertThat(mapping.propertyNames()).containsExactlyInAnyOrder("add", "add.v1", "add.v2", "ack",
                "empty", "clear", "optional", "broad", "payment");
        assertThat(mapping.required("add")).isEqualTo(mapping.required("add.v1"));
        assertThat(schema.required("oneOf").size()).isEqualTo(8);
        assertThat(response).contains("first_name", "public_label", "item_count", "idempotencyId");

        // Act & Assert
        mvc.perform(get(COMMANDS_PATH + OPENAPI_SUFFIX)).andExpect(status().isNotFound());
        sample(mvc, samples, "add", "{\"first_name\":\"Ada\"}", key, 200);
        sample(mvc, samples, "add.v1", "{\"first_name\":\"Ada\"}", key, 200);
        sample(mvc, samples, "add.v2", "{\"item_count\":3}", UUID.randomUUID(), 200);
        replay(mvc, samples, "ack", 204, "");
        replay(mvc, samples, "empty", 204, "");
        replay(mvc, samples, "clear", 204, "");
        replay(mvc, samples, "optional", 200, "null");
        replay(mvc, samples, "broad", 200, "\"INSTANCE\"");
        sample(mvc, samples, "add", "{}", UUID.randomUUID(), 400);
        assertThat(samples.get(samples.size() - 1).at("/body/errors/0/field").asString()).isEqualTo("first_name");
        sample(mvc, samples, "add.v3", "{}", UUID.randomUUID(), 400);
        sample(mvc, samples, "add", "{\"first_name\":\"Bob\"}", key, 409);

        // Arrange
        var paymentKey = UUID.randomUUID();
        var payment = """
                {"idempotencyId":"external","details":{"idempotencyId":"nested"}}
                """;
        var paymentSchema = document.at(mapping.required("payment").asString().substring(1));

        // Act & Assert
        assertThat(paymentSchema.at("/properties/data/properties/idempotencyId/type").asString()).isEqualTo("string");
        assertThat(paymentSchema.at("/properties/idempotencyId/format").asString()).isEqualTo("uuid");
        sample(mvc, samples, "payment", payment, paymentKey, 200);
        assertThat(samples.get(samples.size() - 1).at("/body").asString()).isEqualTo("external:nested");
        sample(mvc, samples, "payment", payment.replace("external", "different"), paymentKey, 409);

        // Export only synthetic test data for the independent CI validator.
        mapper.writeValue(Path.of("target", "openapi-fixture.json").toFile(), fixture);
    }

    @Test
    void contextPathIsRequestScopedAndSeparateFromTheCommandRoute(@Autowired WebApplicationContext context)
            throws Exception {
        // Arrange
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();

        // Act & Assert
        for (var prefix : List.of("/shop", "/shop/api", "")) {
            mvc.perform(get(prefix + CUSTOM_OPENAPI_PATH).contextPath(prefix))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.servers[0].url").value(prefix.isEmpty() ? "/" : prefix))
                    .andExpect(jsonPath("$.paths['" + CUSTOM_COMMANDS_PATH + "'].post.operationId").value("submitCommand"));
        }
    }

    @Test
    void businessKeyAndAliasesWorkWithoutAnEnvelopeKey(@Autowired WebApplicationContext context) throws Exception {
        // Arrange
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        var body = """
                {"type":"payment","data":{"idempotencyId":"external","details":{"idempotencyId":"nested"}}}
                """;

        // Act & Assert
        for (var input : List.of(body, body.replaceFirst("idempotencyId", "reference"))) {
            mvc.perform(post(CUSTOM_COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                            .content(input))
                    .andExpect(status().isOk())
                    .andExpect(header().string(REPLAY_HEADER, "false"))
                    .andExpect(content().string("\"external:nested\""));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class Application {

        @Bean
        CommandTypeRegistry registry() {
            return CommandTypeRegistry.builder()
                    .versioned("add", 1, CreateAccount.class, "add")
                    .versioned("add", 2, Count.class)
                    .register("ack", Acknowledge.class)
                    .register("empty", EmptyAck.class)
                    .register("clear", Clear.class)
                    .register("optional", OptionalValue.class)
                    .register("broad", Broad.class)
                    .register("payment", Payment.class)
                    .build();
        }

        @Bean
        InMemoryCommandExecutionStore store() {
            return new InMemoryCommandExecutionStore();
        }

        @Bean
        Service service() {
            return new Service();
        }
    }

    record CreateAccount(@NotBlank String firstName) implements Command<AccountView> {
    }

    record AccountView(@JsonProperty("public_label") String label, @JsonIgnore String secret) {
    }

    record Count(int itemCount) implements Command<Size> {
    }

    record Size(@JsonValue int value) {
    }

    record Acknowledge() implements Command<NoResult> {
    }

    record EmptyAck() implements Command<NoResult> {
    }

    record Clear() implements Command<Void> {
    }

    record OptionalValue() implements Command<String> {
    }

    record Broad() implements Command<Object> {
    }

    record Payment(@JsonProperty("idempotencyId") @JsonAlias("reference") String referenceId,
                   Details details) implements Command<String> {
    }

    record Details(@JsonProperty("idempotencyId") String idempotencyId) {
    }

    record InternalOnly(String secret) implements Command<Void> {
    }

    static class Service {

        @CommandHandler
        public AccountView create(CreateAccount command) {
            return new AccountView(command.firstName(), "secret");
        }

        @CommandHandler
        public Size count(Count command) {
            return new Size(command.itemCount());
        }

        @CommandHandler
        public NoResult acknowledge(Acknowledge command) {
            return NoResult.INSTANCE;
        }

        @CommandHandler
        public NoResult empty(EmptyAck command) {
            return null;
        }

        @CommandHandler
        public void clear(Clear command) {
        }

        @CommandHandler
        public String optional(OptionalValue command) {
            return null;
        }

        @CommandHandler
        public Object broad(Broad command) {
            return NoResult.INSTANCE;
        }

        @CommandHandler
        public String payment(Payment command) {
            return command.referenceId() + ":" + command.details().idempotencyId();
        }

        @CommandHandler
        public Void internal(InternalOnly command) {
            return null;
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private void replay(MockMvc mvc, ArrayNode samples, String type, int status, String body) throws Exception {
        var key = UUID.randomUUID();
        sample(mvc, samples, type, "{}", key, status);
        var first = samples.get(samples.size() - 1);
        sample(mvc, samples, type, "{}", key, status);
        var replay = samples.get(samples.size() - 1);

        var firstHeaders = first.required("headers");
        var replayHeaders = replay.required("headers");
        assertThat(firstHeaders.required(REPLAY_HEADER).asString()).isEqualTo("false");
        assertThat(replayHeaders.required(REPLAY_HEADER).asString()).isEqualTo("true");
        assertThat(replayHeaders.required(COMMAND_ID_HEADER)).isEqualTo(firstHeaders.required(COMMAND_ID_HEADER));
        assertThat(replayHeaders.required(CORRELATION_ID_HEADER)).isNotEqualTo(firstHeaders.required(CORRELATION_ID_HEADER));
        if (status == 200) {
            assertThat(first.required("body").toString()).isEqualTo(body);
            assertThat(replay.required("body")).isEqualTo(first.required("body"));
        }
    }

    private void sample(MockMvc mvc, ArrayNode samples, String type, String data, UUID key, int status) throws Exception {
        var request = mapper.createObjectNode().put("type", type).put("idempotencyId", key.toString());
        request.set("data", mapper.readTree(data));
        var response = mvc.perform(post(CUSTOM_COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsBytes(request)))
                .andExpect(status().is(status)).andReturn().getResponse();
        var sample = samples.addObject().put("status", status);
        sample.set("request", request);
        var headers = sample.putObject("headers");
        if (status < 300) {
            for (var name : List.of(COMMAND_ID_HEADER, CORRELATION_ID_HEADER, REPLAY_HEADER)) {
                assertThat(response.getHeader(name)).isNotBlank();
                headers.put(name, response.getHeader(name));
            }
        }
        if (status == 204) {
            assertThat(response.getContentAsByteArray()).isEmpty();
        } else {
            var body = response.getContentAsString();
            assertThat(body).doesNotContain("secret", "Exception", "ovh.fahrenheit");
            sample.put("media", response.getContentType());
            sample.set("body", mapper.readTree(body));
        }
    }
}
