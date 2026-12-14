package ovh.fahrenheit.commandkit.example;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ovh.fahrenheit.commandkit.core.IdempotencyScope;
import ovh.fahrenheit.commandkit.core.IdempotencyScopeResolver;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ScopedReplayTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void onlyTheServerPrincipalCanSelectTheReplayNamespace() throws Exception {
        // Arrange
        var key = UUID.randomUUID();

        // Act & Assert
        var alice = mvc.perform(request(key).principal(() -> "alice"))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andReturn().getResponse();

        // Act & Assert
        mvc.perform(request(key).header("Principal-Id", "alice"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(""))
                .andExpect(header().doesNotExist("Command-Id"));

        // Act & Assert
        var bob = mvc.perform(request(key).principal(() -> "bob").header("Principal-Id", "alice"))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andReturn().getResponse();

        // Assert
        assertThat(bob.getContentAsString()).isNotEqualTo(alice.getContentAsString());
        assertThat(bob.getHeader("Command-Id")).isNotEqualTo(alice.getHeader("Command-Id"));

        // Act & Assert
        mvc.perform(request(key).principal(() -> "alice"))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(header().string("Command-Id", alice.getHeader("Command-Id")))
                .andExpect(content().json(alice.getContentAsString()));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Scoping {

        @Bean
        IdempotencyScopeResolver scopeResolver(HttpServletRequest request) {
            return () -> {
                var principal = request.getUserPrincipal();

                return IdempotencyScope.of("user", principal == null ? null : principal.getName());
            };
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private MockHttpServletRequestBuilder request(UUID key) {
        return post("/api/commands").contentType(MediaType.APPLICATION_JSON).content("""
                {"type":"CreateUser","data":{"name":"Ada"},"idempotencyId":"%s"}
                """.formatted(key));
    }
}
