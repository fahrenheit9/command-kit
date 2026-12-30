package ovh.fahrenheit.commandkit.spring;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandContext;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandMetadata;
import ovh.fahrenheit.commandkit.core.CommandValidationException;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static ovh.fahrenheit.commandkit.spring.HttpTestContract.COMMANDS_PATH;
import static ovh.fahrenheit.commandkit.spring.HttpTestContract.CORRELATION_ID_HEADER;

@ExtendWith(OutputCaptureExtension.class)
class CommandProblemTest {

    private static final String REPORT = "Unexpected command HTTP failure";

    private final CommandGateway gateway = mock(CommandGateway.class);

    private final UUID key = UUID.randomUUID();

    @Test
    void reportsOnlyCorrelationAndCodeLocations(CapturedOutput output) throws Exception {
        // Arrange
        var mvc = endpoint(false);
        var correlation = UUID.randomUUID();
        var cause = new IllegalStateException("private-cause");
        cause.addSuppressed(new RuntimeException("private-suppressed"));
        when(gateway.execute(any())).thenThrow(new RuntimeException("private-wrapper", cause));

        // Act
        var response = mvc.perform(post(COMMANDS_PATH).header(CORRELATION_ID_HEADER, correlation)
                        .contentType(MediaType.APPLICATION_JSON).content(request()))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn().getResponse();

        // Assert
        assertThat(response.getContentAsString()).doesNotContain("private", "Exception", key.toString(), "locations");
        assertThat(output.getAll()).containsOnlyOnce(REPORT).contains("ERROR", correlation.toString(),
                        "IllegalStateException", "CommandProblemTest.reportsOnlyCorrelationAndCodeLocations:")
                .doesNotContain("private", key.toString());
    }

    @Test
    void usesEffectiveHostCorrelationWithoutMetadata(CapturedOutput output) {
        // Arrange
        var mvc = endpoint(true);
        var metadata = new CommandMetadata(UUID.randomUUID(), Map.of("user", "private-metadata"));
        when(gateway.execute(any())).thenThrow(new IllegalArgumentException("private-value"));

        // Act
        CommandContext.withMetadata(metadata, () -> {
            try {
                return mvc.perform(post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON).content(request()))
                        .andExpect(status().isInternalServerError());
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });

        // Assert
        assertThat(output.getAll()).containsOnlyOnce(REPORT).contains(metadata.correlationId().toString())
                .doesNotContain("private", key.toString());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void exposesOnlyPublicNestedFieldsWhenEnabled(boolean enabled, CapturedOutput output) throws Exception {
        // Arrange
        var mvc = endpoint(enabled);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var command = new Save(List.of(new Address("private-value")), null, Map.of("private-key", ""));
            var violations = factory.getValidator().validate(command);
            when(gateway.execute(any())).thenThrow(new ConstraintViolationException(violations));
        }

        // Act
        var result = mvc.perform(post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON).content(request()));

        // Assert
        result.andExpect(status().isBadRequest());
        if (enabled) {
            result.andExpect(jsonPath("$.errors.length()").value(1))
                    .andExpect(jsonPath("$.errors[0].field").value("addresses[0].zip"))
                    .andExpect(jsonPath("$.errors[0].code").value("Size"));
        } else {
            result.andExpect(jsonPath("$.errors").doesNotExist());
        }
        assertThat(result.andReturn().getResponse().getContentAsString())
                .doesNotContain("private", "postalCode", "internal", "Exception", key.toString());
        assertThat(output.getAll()).doesNotContain(REPORT, "private", key.toString());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void onlyPublishesApprovedBusinessCodes(boolean enabled, CapturedOutput output) throws Exception {
        // Arrange
        var mvc = endpoint(enabled);
        when(gateway.execute(any())).thenThrow(new Closed(), new CommandValidationException("private-value"));

        // Act
        var result = mvc.perform(post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON).content(request()));

        // Assert
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").doesNotExist());
        if (enabled) {
            result.andExpect(jsonPath("$.code").value("order_closed"));
        } else {
            result.andExpect(jsonPath("$.code").doesNotExist());
        }

        // Act & Assert
        for (var body : List.of(request(), "{private-json")) {
            var response = mvc.perform(post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").doesNotExist())
                    .andExpect(jsonPath("$.errors").doesNotExist()).andReturn().getResponse();
            assertThat(response.getContentAsString()).doesNotContain("private", "Exception");
        }

        // Assert
        assertThat(output.getAll()).doesNotContain(REPORT, "private");
    }

    @Test
    void higherPriorityAdviceOwnsTheResponse(CapturedOutput output) throws Exception {
        // Arrange
        var mvc = endpoint(true, new CommandHttpTest.ValidationAdvice());
        when(gateway.execute(any())).thenThrow(new Closed());

        // Act & Assert
        mvc.perform(post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON).content(request()))
                .andExpect(status().is(422)).andExpect(jsonPath("$.code").doesNotExist());

        // Assert
        assertThat(output.getAll()).doesNotContain(REPORT, "private");
    }

    record Save(@Valid List<Address> addresses, @JsonIgnore @NotBlank String internal,
                Map<String, @NotBlank String> entries) implements Command<Void> {
    }

    record Address(@JsonProperty("zip") @Size(max = 3, message = "private-message") String postalCode) {
    }

    static class Closed extends CommandValidationException {

        Closed() {
            super("private-business");
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private MockMvc endpoint(boolean enabled, Object... advice) {
        var mapper = new ObjectMapper();
        var decoder = new CommandDecoder(mapper, new CommandTypeRegistry(Map.of("save", Save.class)));
        var defaults = new CommandHttpAdvice(enabled, mapper, failure -> failure instanceof Closed ? "order_closed" : null);

        var handlers = new ArrayList<>(Arrays.asList(advice));
        handlers.add(defaults);

        return MockMvcBuilders.standaloneSetup(new CommandController(decoder, gateway))
                .setControllerAdvice(handlers.toArray()).build();
    }

    private String request() {
        return """
                {"type":"save","idempotencyId":"%s","data":{"addresses":[{"zip":"private-value"}]}}
                """.formatted(key);
    }
}
