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
import ovh.fahrenheit.commandkit.core.CommandContext;
import ovh.fahrenheit.commandkit.core.CommandMetadataProvider;
import ovh.fahrenheit.commandkit.core.IdempotencyScope;
import ovh.fahrenheit.commandkit.core.IdempotencyScopeResolver;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.COMMANDS_PATH;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.COMMAND_ID_HEADER;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.CONTEXT_PATH;
import static ovh.fahrenheit.commandkit.example.HttpTestContract.REPLAY_HEADER;

@SpringBootTest
@AutoConfigureMockMvc
class ScopedReplayTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AtomicInteger providerCalls;

    @Test
    void onlyTheServerPrincipalCanSelectTheReplayNamespace() throws Exception {
        // Arrange
        var key = UUID.randomUUID();
        var correlation = UUID.randomUUID().toString();

        // Assert
        assertThat(providerCalls).hasValue(0);

        // Act & Assert
        var alice = mvc.perform(request(key).principal(() -> "alice").header("Correlation-Id", correlation))
                .andExpect(header().string("Correlation-Id", correlation))
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAY_HEADER, "false"))
                .andReturn().getResponse();

        // Act & Assert
        mvc.perform(request(key).header("Principal-Id", "alice"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().doesNotExist(COMMAND_ID_HEADER));

        // Act & Assert
        var bob = mvc.perform(request(key).principal(() -> "bob").header("Principal-Id", "alice"))
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAY_HEADER, "false"))
                .andReturn().getResponse();

        // Assert
        assertThat(bob.getContentAsString()).isNotEqualTo(alice.getContentAsString());
        assertThat(bob.getHeader(COMMAND_ID_HEADER)).isNotEqualTo(alice.getHeader(COMMAND_ID_HEADER));

        // Act & Assert
        mvc.perform(request(key).principal(() -> "alice"))
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAY_HEADER, "true"))
                .andExpect(header().string(COMMAND_ID_HEADER, alice.getHeader(COMMAND_ID_HEADER)))
                .andExpect(content().json(alice.getContentAsString()));

        // Assert
        assertThat(providerCalls).hasValue(4);
        assertThat(CommandContext.currentMetadata()).isEmpty();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Scoping {

        @Bean
        AtomicInteger providerCalls() {
            return new AtomicInteger();
        }

        @Bean
        CommandMetadataProvider metadataProvider(HttpServletRequest request, AtomicInteger providerCalls) {
            return () -> {
                providerCalls.incrementAndGet();
                var principal = request.getUserPrincipal();

                return principal == null ? Map.of() : Map.of("user", principal.getName());
            };
        }

        @Bean
        IdempotencyScopeResolver scopeResolver() {
            return () -> IdempotencyScope.of("user",
                    CommandContext.currentMetadata().orElseThrow().attributes().get("user"));
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private MockHttpServletRequestBuilder request(UUID key) {
        return post(COMMANDS_PATH).contextPath(CONTEXT_PATH).contentType(MediaType.APPLICATION_JSON).content("""
                {"type":"CreateUser","data":{"name":"Ada"},"idempotencyId":"%s"}
                """.formatted(key));
    }
}
