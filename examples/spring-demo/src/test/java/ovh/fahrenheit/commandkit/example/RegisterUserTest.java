package ovh.fahrenheit.commandkit.example;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import ovh.fahrenheit.commandkit.example.user.RegisterUserValidator;
import ovh.fahrenheit.commandkit.example.user.command.RegisterUserCommand;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ovh.fahrenheit.commandkit.example.user.EmailAlreadyUsedException;
import ovh.fahrenheit.commandkit.example.user.User;
import ovh.fahrenheit.commandkit.example.user.UserId;
import ovh.fahrenheit.commandkit.example.user.UserRepository;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.COMMANDS_PATH;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.CONTEXT_PATH;

@SpringBootTest
@AutoConfigureMockMvc
class RegisterUserTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    @MockitoSpyBean
    private UserRepository users;

    @MockitoSpyBean
    private RegisterUserValidator validator;

    @Test
    void duplicateEmailIsRejectedBeforeASecondInsert() throws Exception {
        // Arrange
        var email = "ada@example.com";
        register(UUID.randomUUID(), email).andExpect(status().isOk());

        // Act & Assert
        register(UUID.randomUUID(), " Ada@Example.com ").andExpect(status().isConflict());

        // Assert
        verify(users).register(any(User.class), eq(email));
    }

    @Test
    void replaySkipsTheUniquenessCheck() throws Exception {
        // Arrange
        var key = UUID.randomUUID();
        var email = "grace@example.com";
        var first = register(key, email).andExpect(status().isOk()).andReturn();

        // Act & Assert
        register(key, email).andExpect(status().isOk())
                .andExpect(content().json(first.getResponse().getContentAsString()));

        // Assert
        verify(validator).validate(new RegisterUserCommand("Example", email));
    }

    @Test
    void invalidEmailIsRejected() throws Exception {
        // Act & Assert
        register(UUID.randomUUID(), "invalid").andExpect(status().isBadRequest());
    }

    @Test
    void repositoryRejectsDuplicatesEvenWhenBypassingTheValidator() {
        // Arrange
        var email = "lin@example.com";
        var first = new User(new UserId(UUID.randomUUID()), "Lin");
        var second = new User(new UserId(UUID.randomUUID()), "Sam");
        users.register(first, email);

        // Act & Assert
        assertThatThrownBy(() -> users.register(second, email))
                .isInstanceOf(EmailAlreadyUsedException.class);
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private ResultActions register(UUID key, String email) throws Exception {
        var request = mapper.createObjectNode();
        request.put("type", "RegisterUser");
        request.put("idempotencyId", key.toString());
        request.putObject("data").put("name", "Example").put("email", email);

        return mvc.perform(post(COMMANDS_PATH).contextPath(CONTEXT_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(request)));
    }
}
