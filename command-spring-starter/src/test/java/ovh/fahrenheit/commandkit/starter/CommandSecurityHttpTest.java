package ovh.fahrenheit.commandkit.starter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandReceipt;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;
import ovh.fahrenheit.commandkit.core.IdempotencyScope;
import ovh.fahrenheit.commandkit.core.IdempotencyScopeResolver;
import ovh.fahrenheit.commandkit.core.ScopedCommandExecutionStore;
import ovh.fahrenheit.commandkit.spring.CommandAuthorize;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;
import ovh.fahrenheit.commandkit.spring.SpringSecurityIdempotencyScopeResolver;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static ovh.fahrenheit.commandkit.starter.HttpTestContract.COMMANDS_PATH;
import static ovh.fahrenheit.commandkit.starter.HttpTestContract.COMMAND_ID_HEADER;
import static ovh.fahrenheit.commandkit.starter.HttpTestContract.REPLAY_HEADER;

@SpringBootTest(classes = CommandSecurityHttpTest.Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"commandkit.web.enabled=true", "server.address=127.0.0.1"})
class CommandSecurityHttpTest {

    private static final String PASSWORD = UUID.randomUUID().toString();

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryUserDetailsManager users;

    @Autowired
    private Store store;

    @Autowired
    private Reports reports;

    @AfterEach
    void closeClient() {
        client.close();
    }

    @Test
    void sharedEndpointAllowsPublicCommandsButRequiresAuthenticationForReports() throws Exception {
        // Arrange
        var calls = reports.calls.get();

        // Act
        var open = submit("ping", null, null);
        var protectedResponse = submit("report", null, null);

        // Assert
        assertThat(open.statusCode()).isEqualTo(200);
        assertThat(open.body()).isEqualTo("pong");
        assertDenied(protectedResponse, 401);
        assertThat(reports.calls.get()).isEqualTo(calls);
    }

    @Test
    void wrongRoleCannotProbeAKeyOrExecuteTheHandler() throws Exception {
        // Arrange
        var key = UUID.randomUUID();
        var calls = reports.calls.get();

        // Act
        var response = submit("report", "guest", key);

        // Assert
        assertDenied(response, 403);
        assertThat(store.lookups(key)).isZero();
        assertThat(reports.calls.get()).isEqualTo(calls);
    }

    @Test
    void replayRechecksCurrentRolesBeforeOpeningTheStore() throws Exception {
        // Arrange
        var key = UUID.randomUUID();
        var calls = reports.calls.get();
        users.createUser(account("alice", "READER"));

        // Act
        var first = submit("report", "alice", key);
        var replay = submit("report", "alice", key);

        // Assert
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.body()).isEqualTo("report-alice");
        assertThat(first.headers().firstValue(REPLAY_HEADER)).contains("false");
        assertThat(first.headers().firstValue(COMMAND_ID_HEADER)).isPresent();
        assertThat(replay.statusCode()).isEqualTo(200);
        assertThat(replay.body()).isEqualTo(first.body());
        assertThat(replay.headers().firstValue(COMMAND_ID_HEADER)).isEqualTo(first.headers().firstValue(COMMAND_ID_HEADER));
        assertThat(replay.headers().firstValue(REPLAY_HEADER)).contains("true");
        assertThat(store.lookups(key)).isEqualTo(2);
        assertThat(reports.calls.get()).isEqualTo(calls + 1);

        // Arrange
        users.updateUser(account("alice", "GUEST"));

        // Act
        var revoked = submit("report", "alice", key);
        var anonymous = submit("report", null, key);

        // Assert
        assertDenied(revoked, 403);
        assertDenied(anonymous, 401);
        assertThat(store.lookups(key)).isEqualTo(2);
        assertThat(reports.calls.get()).isEqualTo(calls + 1);
    }

    @Test
    void authenticatedReadersHaveIndependentResultsForTheSameKey() throws Exception {
        // Arrange
        var key = UUID.randomUUID();

        // Act
        var first = submit("report", "bob", key);
        var second = submit("report", "carol", key);

        // Assert
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.body()).isEqualTo("report-bob");
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(second.body()).isEqualTo("report-carol");
        assertThat(second.headers().firstValue(REPLAY_HEADER)).contains("false");
        assertThat(second.headers().firstValue(COMMAND_ID_HEADER)).isNotEqualTo(first.headers().firstValue(COMMAND_ID_HEADER));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class Application {

        @Bean
        SecurityFilterChain security(HttpSecurity http) throws Exception {
            // Let the command rule decide access on this shared test endpoint.
            return http.authorizeHttpRequests(requests -> requests
                            .requestMatchers(COMMANDS_PATH).permitAll()
                            .anyRequest().denyAll())
                    .csrf(csrf -> csrf.ignoringRequestMatchers(COMMANDS_PATH))
                    .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .httpBasic(Customizer.withDefaults())
                    .build();
        }

        @Bean
        InMemoryUserDetailsManager users() {
            return new InMemoryUserDetailsManager(account("guest", "GUEST"),
                    account("bob", "READER"), account("carol", "READER"));
        }

        @Bean
        CommandTypeRegistry registry() {
            return new CommandTypeRegistry(Map.of("ping", Ping.class, "report", Report.class));
        }

        @Bean
        Reports reports() {
            return new Reports();
        }

        @Bean
        Store store() {
            return new Store();
        }

        @Bean
        IdempotencyScopeResolver scopeResolver() {
            return SpringSecurityIdempotencyScopeResolver.byPrincipal();
        }
    }

    record Report() implements Command<String> {
    }

    record Ping() implements Command<String> {
    }

    static class Reports {

        private final AtomicInteger calls = new AtomicInteger();

        @CommandHandler
        public String ping(Ping command) {
            return "pong";
        }

        @CommandHandler
        @CommandAuthorize("hasRole('READER')")
        public String read(Report command) {
            calls.incrementAndGet();

            return "report-" + SecurityContextHolder.getContext().getAuthentication().getName();
        }
    }

    /** Test fixture for the single keyed command with a fixed empty payload. */
    static class Store implements ScopedCommandExecutionStore {

        private final Map<Key, CommandExecution<?>> entries = new HashMap<>();

        private final Map<IdempotencyKey, Integer> lookups = new HashMap<>();

        @Override
        @SuppressWarnings("unchecked")
        public synchronized <R> CommandExecution<R> executeScoped(IdempotencyScope scope,
                CommandSubmission<R> submission, CommandReceipt candidate, Supplier<R> handler) {
            var key = new Key(scope, submission.idempotencyKey());
            lookups.merge(key.id(), 1, Integer::sum);
            var prior = entries.get(key);

            if (prior != null) {
                return (CommandExecution<R>) prior.asReplay();
            }

            var execution = new CommandExecution<>(candidate, handler.get());
            entries.put(key, execution);

            return execution;
        }

        synchronized int lookups(UUID id) {
            return lookups.getOrDefault(new IdempotencyKey(id), 0);
        }

        private record Key(IdempotencyScope scope, IdempotencyKey id) {
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static UserDetails account(String name, String role) {
        return User.withUsername(name).password("{noop}" + PASSWORD).roles(role).build();
    }

    private HttpResponse<String> submit(String type, String user, UUID key) throws Exception {
        var retry = key == null ? "" : ",\"idempotencyId\":\"" + key + "\"";
        var body = "{\"type\":\"" + type + "\",\"data\":{}" + retry + "}";
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + COMMANDS_PATH))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));

        if (user != null) {
            var credentials = (user + ":" + PASSWORD).getBytes(StandardCharsets.UTF_8);
            request.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(credentials));
        }

        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void assertDenied(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).contains("application/problem+json");
        assertThat(response.body()).contains("\"status\":" + status).doesNotContain("Exception", "ovh.fahrenheit");
        assertThat(response.headers().firstValue(COMMAND_ID_HEADER)).isEmpty();
        assertThat(response.headers().firstValue(REPLAY_HEADER)).isEmpty();
    }
}
