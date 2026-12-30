package ovh.fahrenheit.commandkit.spring;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandExecutionStore;
import ovh.fahrenheit.commandkit.core.CommandFingerprint;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandReceipt;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ovh.fahrenheit.commandkit.spring.HttpTestContract.COMMANDS_PATH;

class CommandJsonTest {

    private final JsonMapper mapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_PROPERTIES)
            .enable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .build();

    private final Store store = new Store();

    private final Prices prices = new Prices();

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(Web.class)
            .withBean(JsonMapper.class, () -> mapper)
            .withBean(CommandTypeRegistry.class, () -> new CommandTypeRegistry(Map.of("price", Price.class)))
            .withBean(Prices.class, () -> prices)
            .withBean(Store.class, () -> store);

    @ParameterizedTest
    @ValueSource(strings = {"12345678901234567.89", "12345678901234567.88", "1.10"})
    void preservesDecimalValueAndScaleThroughDispatchAndReplayComparison(String amount) {
        // Arrange
        context.run(application -> {
            var mvc = mvc(application.getBean(CommandController.class));
            var body = """
                    {"type":"price","data":{"amount":%s,"units":2},"idempotencyId":"8b4de272-376f-4bbd-a6ce-5adb09de7c47"}
                    """.formatted(amount);

            // Act & Assert
            mvc.perform(post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk())
                    .andExpect(content().string(amount));

            // Assert
            assertThat(store.fingerprint).isEqualTo(
                    CommandFingerprinter.SHA256.fingerprint("{\"amount\":" + amount + ",\"units\":2}"));
            assertThat(prices.calls).isOne();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
            """
            {"type":"price","data":{"amount":1,"units":1.5},"idempotencyId":"8b4de272-376f-4bbd-a6ce-5adb09de7c47"}
            """,
            """
            {"type":"price","data":{"amount":1,"units":"2"},"idempotencyId":"8b4de272-376f-4bbd-a6ce-5adb09de7c47"}
            """,
            """
            {"type":"price","data":{"amount":1,"units":2},"extra":1}
            """,
            """
            {"type":"price","data":{"amount":1,"units":2},"idempotencyID":"8b4de272-376f-4bbd-a6ce-5adb09de7c47"}
            """,
            """
            {"type":"price","data":{"amount":1,"units":2,"units":3}}
            """
    })
    void invalidInputNeverReachesStoreOrHandler(String body) {
        // Arrange
        context.run(application -> {
            var mvc = mvc(application.getBean(CommandController.class));

            // Act & Assert
            mvc.perform(post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());

            // Assert
            assertThat(store.fingerprint).isNull();
            assertThat(prices.calls).isZero();
        });
    }

    @Test
    void requiredKeyRejectsMissingKeyWithoutChangingUnrelatedEndpoints() {
        // Arrange
        context.withPropertyValues("commandkit.idempotency.policy=required").run(application -> {
            var mvc = mvc(application.getBean(CommandController.class));

            // Act & Assert
            mvc.perform(post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"type":"price","data":{"amount":1.10,"units":2}}
                                    """))
                    .andExpect(status().isBadRequest());
            mvc.perform(post("/other").contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount":1.10,"units":2.5,"extra":true}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(content().string("2"));

            // Assert
            assertThat(store.fingerprint).isNull();
            assertThat(prices.calls).isZero();
        });
    }

    @EnableCommandKitWeb
    static class Web {
    }

    record Price(BigDecimal amount, int units) implements Command<BigDecimal> {
    }

    static class Prices {

        int calls;

        @CommandHandler
        public BigDecimal price(Price command) {
            calls++;

            return command.amount();
        }
    }

    @RestController
    static class OtherController {

        @PostMapping("/other")
        public int units(@RequestBody Price input) {
            return input.units();
        }
    }

    static class Store implements CommandExecutionStore {

        CommandFingerprint fingerprint;

        @Override
        public <R> CommandExecution<R> execute(CommandSubmission<R> submission, CommandReceipt receipt,
                                               Supplier<R> handler) {
            fingerprint = submission.fingerprint();

            return new CommandExecution<>(receipt, handler.get());
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private MockMvc mvc(CommandController controller) {
        return MockMvcBuilders.standaloneSetup(controller, new OtherController())
                .setControllerAdvice(new CommandHttpAdvice())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .build();
    }
}
