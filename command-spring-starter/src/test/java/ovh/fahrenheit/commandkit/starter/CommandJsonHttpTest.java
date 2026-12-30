package ovh.fahrenheit.commandkit.starter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;

import java.math.BigDecimal;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ovh.fahrenheit.commandkit.starter.HttpTestContract.CUSTOM_COMMANDS_PATH;
import static ovh.fahrenheit.commandkit.starter.HttpTestContract.CUSTOM_OPENAPI_PATH;

@SpringBootTest(classes = CommandJsonHttpTest.Application.class, properties = {
        "commandkit.web.enabled=true",
        "commandkit.web.path=" + CUSTOM_COMMANDS_PATH,
        "spring.jackson.deserialization.fail-on-unknown-properties=false",
        "spring.jackson.deserialization.accept-float-as-int=true",
        "spring.jackson.mapper.accept-case-insensitive-properties=true"
})
class CommandJsonHttpTest {

    private MockMvc mvc;

    @Test
    void webAloneDoesNotPublishTheContract() throws Exception {
        // Act & Assert
        mvc.perform(get(CUSTOM_OPENAPI_PATH)).andExpect(status().isNotFound());
    }

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345678901234567.89", "1.10"})
    void unkeyedRequestsPreserveDecimalValueAndScale(String amount) throws Exception {
        // Arrange
        var body = """
                {"type":"price","data":{"amount":%s,"units":2}}
                """.formatted(amount);

        // Act & Assert
        mvc.perform(post(CUSTOM_COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(content().string(amount));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            """
            {"type":"price","data":{"amount":1,"units":1.5}}
            """,
            """
            {"type":"price","data":{"amount":1,"units":"2"}}
            """,
            """
            {"type":"price","data":{"amount":1,"units":2},"idempotencyID":"8b4de272-376f-4bbd-a6ce-5adb09de7c47"}
            """
    })
    void rejectsInvalidInputWithPermissiveHostSettings(String body) throws Exception {
        // Act & Assert
        mvc.perform(post(CUSTOM_COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class Application {

        @Bean
        CommandTypeRegistry registry() {
            return new CommandTypeRegistry(Map.of("price", Price.class));
        }

        @Bean
        Prices prices() {
            return new Prices();
        }
    }

    record Price(BigDecimal amount, int units) implements Command<BigDecimal> {
    }

    static class Prices {

        @CommandHandler
        public BigDecimal price(Price command) {
            return command.amount();
        }
    }
}
