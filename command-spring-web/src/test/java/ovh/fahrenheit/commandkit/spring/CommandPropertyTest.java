package ovh.fahrenheit.commandkit.spring;

import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.server.ResponseStatusException;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandValidationException;
import ovh.fahrenheit.commandkit.core.CommandValidator;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ovh.fahrenheit.commandkit.spring.HttpTestContract.COMMANDS_PATH;

class CommandPropertyTest {

    private final JsonMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.USE_NULL_FOR_MISSING_REFERENCE_VALUES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .build();

    private final CommandTypeRegistry types = new CommandTypeRegistry(Map.of("register", Register.class));

    private final Accounts accounts = new Accounts();

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void oldClientsCanOmitNewPropertiesAndExplicitNullHasTheSameMeaning(boolean validation) {
        // Arrange
        context(validation).run(application -> {
            var mvc = mvc(application.getBean(CommandController.class));
            var expected = new Register("Ada", 1, null, Optional.empty(), "en");

            // Act & Assert
            submit(mvc, """
                    {"name":"Ada","version":1}
                    """).andExpect(status().isOk());

            // Assert
            assertThat(accounts.received).isEqualTo(expected);

            // Act & Assert
            submit(mvc, """
                    {"name":"Ada","version":1,"email":null,"phone":null,"language":null}
                    """).andExpect(status().isOk());

            // Assert
            assertThat(accounts.received).isEqualTo(expected);
            assertThat(accounts.calls).isEqualTo(2);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsMistypedInputsWithoutEchoingTheRequest(boolean validation) {
        // Arrange
        context(validation).run(application -> {
            var mvc = mvc(application.getBean(CommandController.class));

            // Act & Assert
            for (var data : new String[] {
                    "{\"name\":\"private\",\"version\":2.5}",
                    "{\"name\":\"private\",\"version\":\"private\"}",
                    "{\"name\":\"private\",\"version\":1,\"email\":42}"
            }) {
                submit(mvc, data).andExpect(status().isBadRequest())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                            .doesNotContain("private", "Exception", "Name is required"));
            }

            // Assert
            assertThat(accounts.calls).isZero();
        });
    }

    @Test
    void suppliedValuesReachTheHandler() {
        // Arrange
        context(true).run(application -> {
            var mvc = mvc(application.getBean(CommandController.class));

            // Act & Assert
            submit(mvc, """
                    {"name":"Ada","version":2,"email":"a@example.org","phone":"123","language":"fr"}
                    """).andExpect(status().isOk());

            // Assert
            assertThat(accounts.received).isEqualTo(new Register("Ada", 2, "a@example.org", Optional.of("123"), "fr"));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"name\":null,\"version\":null}"})
    void missingAndNullInputsReachTheHandlerWithoutValidators(String data) {
        // Arrange
        context(false).run(application -> {
            var mvc = mvc(application.getBean(CommandController.class));

            // Act & Assert
            submit(mvc, data).andExpect(status().isOk());

            // Assert
            assertThat(accounts.received).isEqualTo(new Register(null, 0, null, Optional.empty(), "en"));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"name\":null}", "{\"name\":\" \",\"email\":\"private\"}"})
    void jakartaValidationRejectsMissingNullAndBlankNames(String data) {
        // Arrange
        context(true).run(application -> {
            var mvc = mvc(application.getBean(CommandController.class));

            // Act & Assert
            submit(mvc, data).andExpect(status().isBadRequest())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                            .doesNotContain("private", "Exception", "Name is required"));

            // Assert
            assertThat(accounts.calls).isZero();
        });
    }

    @Test
    void customValidatorReceivesIncompleteCommandsWithoutJakartaValidation() {
        // Arrange
        var validator = new NameValidator();
        context(false).withBean(NameValidator.class, () -> validator).run(application -> {
            var mvc = mvc(application.getBean(CommandController.class));

            // Act & Assert
            submit(mvc, "{}").andExpect(status().isBadRequest())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                            .doesNotContain("private", "Exception", "Name is required"));

            // Assert
            assertThat(validator.received).isEqualTo(new Register(null, 0, null, Optional.empty(), "en"));
            assertThat(accounts.calls).isZero();
        });
    }

    @Test
    void olderServerStillRejectsANewFieldWithoutDisclosingItsValue() {
        // Arrange
        var legacy = new CommandTypeRegistry(Map.of("register", LegacyRegister.class));
        var decoder = new CommandDecoder(mapper, legacy);
        var request = new CommandEnvelope("register", mapper.readTree("""
                {"name":"Ada","version":1,"email":"private@example.org"}
                """), null);

        // Act & Assert
        assertThatThrownBy(() -> decoder.decode(request))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(error.getReason()).isEqualTo("Invalid command data");
                })
                .hasNoCause();
    }

    @Test
    void unchangedInputSurvivesRecordEvolutionButExplicitDefaultsChangeTheFingerprint() {
        // Arrange
        var decoder = new CommandDecoder(mapper, types);
        var key = UUID.randomUUID();
        var old = new CommandEnvelope("register", mapper.readTree("""
                {"name":"Ada","version":1}
                """), key);
        var current = new CommandEnvelope("register", mapper.readTree("""
                {"name":"Ada","version":1,"email":null,"phone":null,"language":"en"}
                """), key);
        var changed = new CommandEnvelope("register", mapper.readTree("""
                {"name":"Ada","version":1,"language":"fr"}
                """), key);

        var legacy = new CommandDecoder(mapper, new CommandTypeRegistry(Map.of("register", LegacyRegister.class)));

        // Act
        var original = legacy.decode(old).fingerprint();
        var upgraded = decoder.decode(old).fingerprint();
        var explicit = decoder.decode(current).fingerprint();
        var different = decoder.decode(changed).fingerprint();

        // Assert
        assertThat(original).isNotNull().isEqualTo(upgraded).isNotEqualTo(explicit).isNotEqualTo(different);
    }

    @EnableCommandKitWeb
    static class Web {
    }

    record LegacyRegister(String name, int version) implements Command<String> {
    }

    record Register(@NotBlank String name, int version, String email,
                    Optional<String> phone, String language) implements Command<String> {

        Register {
            if (language == null) {
                language = "en";
            }
        }
    }

    static class Accounts {

        Register received;

        int calls;

        @CommandHandler
        public String register(Register command) {
            received = command;
            calls++;

            return "ok";
        }
    }

    static class NameValidator implements CommandValidator<Register> {

        Register received;

        @Override
        public void validate(Register command) {
            received = command;

            if (command.name() == null) {
                throw new CommandValidationException("Name is required");
            }
        }
    }


    ////////////////////
    // HELPER METHODS
    ////////////////////

    private ApplicationContextRunner context(boolean validation) {
        var runner = new ApplicationContextRunner().withUserConfiguration(Web.class)
                .withBean(JsonMapper.class, () -> mapper)
                .withBean(CommandTypeRegistry.class, () -> types)
                .withBean(Accounts.class, () -> accounts);

        if (validation) {
            return runner.withBean(LocalValidatorFactoryBean.class);
        }

        return runner;
    }

    private MockMvc mvc(CommandController controller) {
        return MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new CommandHttpAdvice()).build();
    }

    private ResultActions submit(MockMvc mvc, String data) throws Exception {
        return mvc.perform(post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"register\",\"data\":" + data + "}"));
    }
}
